#include <jni.h>

#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <dlfcn.h>

#include <mpv/client.h>
#include <mpv/render.h>
#include <mpv/render_gl.h>

#include <condition_variable>
#include <mutex>
#include <string>
#include <thread>

#include "jni_utils.h"
#include "log.h"
#include "globals.h"
#include "render.h"

#ifndef EGL_CONTEXT_CLIENT_VERSION
#define EGL_CONTEXT_CLIENT_VERSION 0x3098
#endif
#ifndef EGL_OPENGL_ES2_BIT
#define EGL_OPENGL_ES2_BIT 0x0004
#endif

namespace {

struct Renderer {
    explicit Renderer(const std::string &renderer_name)
        : rendererName(renderer_name) {}

    std::mutex mutex;
    std::condition_variable cv;
    std::thread thread;

    std::string rendererName;

    // State shared between the JNI thread and the render thread.
    ANativeWindow *pendingWindow = nullptr;
    bool surfaceRequested = false;
    bool detachRequested = false;
    bool surfaceReady = false;
    bool surfaceDetached = true;
    bool exitRequested = false;
    bool resizeRequested = false;
    bool redrawRequested = false;
    bool frameAvailable = false;
    bool failed = false;
    int surfaceWidth = 0;
    int surfaceHeight = 0;
    EGLint nativeFormat = 0;

    // Render thread only.
    EGLDisplay display = EGL_NO_DISPLAY;
    EGLConfig config = nullptr;
    EGLContext context = EGL_NO_CONTEXT;
    EGLSurface surface = EGL_NO_SURFACE;
    EGLSurface offscreenSurface = EGL_NO_SURFACE;
    ANativeWindow *window = nullptr;
    mpv_render_context *mpvCtx = nullptr;
    bool contextCurrentOffscreen = false;

    void start() {
        thread = std::thread(&Renderer::threadMain, this);
    }

    void requestRedraw() {
        {
            std::lock_guard<std::mutex> lock(mutex);
            frameAvailable = true;
        }
        cv.notify_all();
    }

    static void updateCallback(void *ctx) {
        static_cast<Renderer *>(ctx)->requestRedraw();
    }

    static void *getProcAddress(void *ctx, const char *name) {
        (void)ctx;
        void *proc = reinterpret_cast<void *>(eglGetProcAddress(name));
        if (!proc) {
            static void *libgles = dlopen("libGLESv2.so", RTLD_LAZY | RTLD_LOCAL);
            if (libgles)
                proc = dlsym(libgles, name);
        }
        if (!proc)
            proc = dlsym(RTLD_DEFAULT, name);
        return proc;
    }

    bool createEglContext() {
        display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if (display == EGL_NO_DISPLAY) {
            ALOGE("eglGetDisplay failed");
            return false;
        }
        if (!eglInitialize(display, nullptr, nullptr)) {
            ALOGE("eglInitialize failed");
            display = EGL_NO_DISPLAY;
            return false;
        }
        if (!eglBindAPI(EGL_OPENGL_ES_API)) {
            ALOGE("eglBindAPI failed");
            eglTerminate(display);
            display = EGL_NO_DISPLAY;
            return false;
        }

        EGLint attribs[] = {
            EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
            EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
            EGL_RED_SIZE, 8,
            EGL_GREEN_SIZE, 8,
            EGL_BLUE_SIZE, 8,
            EGL_ALPHA_SIZE, 0,
            EGL_NONE
        };
        EGLint num_configs = 0;
        if (!eglChooseConfig(display, attribs, &config, 1, &num_configs) ||
            num_configs < 1) {
            ALOGE("eglChooseConfig failed");
            eglTerminate(display);
            display = EGL_NO_DISPLAY;
            config = nullptr;
            return false;
        }

        EGLint egl_format = 0;
        if (eglGetConfigAttrib(display, config, EGL_NATIVE_VISUAL_ID, &egl_format))
            nativeFormat = egl_format;

        EGLint context_attribs[] = {
            EGL_CONTEXT_CLIENT_VERSION, 2,
            EGL_NONE
        };
        context = eglCreateContext(display, config, EGL_NO_CONTEXT, context_attribs);
        if (context == EGL_NO_CONTEXT) {
            ALOGE("eglCreateContext failed: 0x%x", eglGetError());
            eglTerminate(display);
            display = EGL_NO_DISPLAY;
            config = nullptr;
            return false;
        }
        return true;
    }

    bool createMpvRenderContext() {
        if (mpvCtx)
            return true;

        mpv_opengl_init_params init_params = {
            getProcAddress,
            nullptr,
        };
        mpv_render_param params[] = {
            { MPV_RENDER_PARAM_API_TYPE,
              const_cast<char *>(MPV_RENDER_API_TYPE_OPENGL) },
            { MPV_RENDER_PARAM_OPENGL_INIT_PARAMS, &init_params },
            { MPV_RENDER_PARAM_RENDERER,
              const_cast<char *>(rendererName.c_str()) },
            { static_cast<mpv_render_param_type>(0), nullptr },
        };

        int err = mpv_render_context_create(&mpvCtx, g_mpv, params);
        if (err < 0) {
            ALOGE("mpv_render_context_create failed: %s", mpv_error_string(err));
            mpvCtx = nullptr;
            return false;
        }
        mpv_render_context_set_update_callback(mpvCtx, updateCallback, this);
        return true;
    }

    bool setupSurface(ANativeWindow *newWindow, int width, int height) {
        if (display == EGL_NO_DISPLAY || context == EGL_NO_CONTEXT) {
            if (!createEglContext())
                return false;
        }

        if (width <= 0)
            width = ANativeWindow_getWidth(newWindow);
        if (height <= 0)
            height = ANativeWindow_getHeight(newWindow);
        if (width <= 0)
            width = 1;
        if (height <= 0)
            height = 1;

        ANativeWindow_setBuffersGeometry(newWindow, width, height, nativeFormat);

        EGLSurface newSurface = eglCreateWindowSurface(
            display, config, static_cast<EGLNativeWindowType>(newWindow), nullptr);
        if (newSurface == EGL_NO_SURFACE) {
            ALOGE("eglCreateWindowSurface failed: 0x%x", eglGetError());
            return false;
        }
        if (!eglMakeCurrent(display, newSurface, newSurface, context)) {
            ALOGE("eglMakeCurrent failed: 0x%x", eglGetError());
            eglDestroySurface(display, newSurface);
            return false;
        }

        surface = newSurface;
        window = newWindow;
        surfaceWidth = width;
        surfaceHeight = height;
        contextCurrentOffscreen = false;

        if (!createMpvRenderContext()) {
            eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            eglDestroySurface(display, surface);
            surface = EGL_NO_SURFACE;
            // The caller still owns newWindow and releases it on failure.
            window = nullptr;
            return false;
        }
        return true;
    }

    bool makeOffscreenContextCurrent() {
        if (display == EGL_NO_DISPLAY || context == EGL_NO_CONTEXT)
            return false;
        if (eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, context)) {
            contextCurrentOffscreen = true;
            return true;
        }
        if (offscreenSurface == EGL_NO_SURFACE) {
            EGLint attrs[] = { EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE };
            offscreenSurface = eglCreatePbufferSurface(display, config, attrs);
        }
        if (offscreenSurface != EGL_NO_SURFACE &&
            eglMakeCurrent(display, offscreenSurface, offscreenSurface, context)) {
            contextCurrentOffscreen = true;
            return true;
        }
        contextCurrentOffscreen = false;
        return false;
    }

    void destroySurface() {
        if (surface != EGL_NO_SURFACE) {
            eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            eglDestroySurface(display, surface);
            surface = EGL_NO_SURFACE;
        }
        if (window) {
            ANativeWindow_release(window);
            window = nullptr;
        }
        contextCurrentOffscreen = false;
        makeOffscreenContextCurrent();
    }

    void skipFrame() {
        if (!mpvCtx)
            return;
        int skip = 1;
        int block_for_target_time = 0;
        mpv_render_param params[] = {
            { MPV_RENDER_PARAM_SKIP_RENDERING, &skip },
            { MPV_RENDER_PARAM_BLOCK_FOR_TARGET_TIME, &block_for_target_time },
            { static_cast<mpv_render_param_type>(0), nullptr },
        };
        int err = mpv_render_context_render(mpvCtx, params);
        if (err < 0) {
            ALOGE("mpv_render_context_render (skip) failed: %s",
                  mpv_error_string(err));
            return;
        }
        mpv_render_context_report_swap(mpvCtx);
    }

    void renderFrame(int width, int height) {
        if (!mpvCtx || surface == EGL_NO_SURFACE || display == EGL_NO_DISPLAY)
            return;
        if (width <= 0 || height <= 0) {
            if (window) {
                width = ANativeWindow_getWidth(window);
                height = ANativeWindow_getHeight(window);
            }
        }
        if (width <= 0)
            width = 1;
        if (height <= 0)
            height = 1;

        mpv_opengl_fbo fbo = {
            0,
            width,
            height,
            0,
        };
        // We render to the EGL window's default framebuffer, whose coordinate
        // system is flipped compared to an FBO texture.
        int flip_y = 1;
        mpv_render_param params[] = {
            { MPV_RENDER_PARAM_OPENGL_FBO, &fbo },
            { MPV_RENDER_PARAM_FLIP_Y, &flip_y },
            { static_cast<mpv_render_param_type>(0), nullptr },
        };

        int err = mpv_render_context_render(mpvCtx, params);
        if (err < 0) {
            ALOGE("mpv_render_context_render failed: %s", mpv_error_string(err));
            return;
        }
        if (!eglSwapBuffers(display, surface)) {
            ALOGE("eglSwapBuffers failed: 0x%x", eglGetError());
            return;
        }
        mpv_render_context_report_swap(mpvCtx);
    }

    void cleanupRenderer() {
        if (display != EGL_NO_DISPLAY && context != EGL_NO_CONTEXT) {
            bool current = false;
            if (surface != EGL_NO_SURFACE)
                current = eglMakeCurrent(display, surface, surface, context);
            if (!current) {
                current = eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, context);
                if (!current) {
                    if (offscreenSurface == EGL_NO_SURFACE) {
                        EGLint attrs[] = { EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE };
                        offscreenSurface = eglCreatePbufferSurface(display, config, attrs);
                    }
                    if (offscreenSurface != EGL_NO_SURFACE)
                        current = eglMakeCurrent(display, offscreenSurface, offscreenSurface, context);
                }
            }
            if (!current)
                ALOGW("Could not make EGL context current for cleanup");
        }
        if (mpvCtx) {
            mpv_render_context_free(mpvCtx);
            mpvCtx = nullptr;
        }
        if (display != EGL_NO_DISPLAY) {
            eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            if (surface != EGL_NO_SURFACE) {
                eglDestroySurface(display, surface);
                surface = EGL_NO_SURFACE;
            }
            if (offscreenSurface != EGL_NO_SURFACE) {
                eglDestroySurface(display, offscreenSurface);
                offscreenSurface = EGL_NO_SURFACE;
            }
            if (context != EGL_NO_CONTEXT) {
                eglDestroyContext(display, context);
                context = EGL_NO_CONTEXT;
            }
            eglTerminate(display);
            display = EGL_NO_DISPLAY;
        }
        if (window) {
            ANativeWindow_release(window);
            window = nullptr;
        }
        config = nullptr;
    }

    void threadMain() {
        std::unique_lock<std::mutex> lock(mutex);
        while (true) {
            cv.wait(lock, [this] {
                return exitRequested || surfaceRequested || detachRequested ||
                       resizeRequested || frameAvailable || redrawRequested;
            });

            if (exitRequested) {
                lock.unlock();
                break;
            }

            if (detachRequested) {
                destroySurface();
                detachRequested = false;
                surfaceReady = false;
                surfaceDetached = true;
                cv.notify_all();
                continue;
            }

            if (surfaceRequested) {
                ANativeWindow *newWindow = pendingWindow;
                pendingWindow = nullptr;
                surfaceRequested = false;
                surfaceReady = false;
                surfaceDetached = false;
                int width = surfaceWidth;
                int height = surfaceHeight;
                if (surface != EGL_NO_SURFACE || window)
                    destroySurface();

                lock.unlock();
                bool ok = newWindow && setupSurface(newWindow, width, height);
                lock.lock();
                if (!ok) {
                    ALOGE("Failed to attach render surface");
                    if (newWindow)
                        ANativeWindow_release(newWindow);
                    failed = true;
                    surfaceDetached = true;
                } else {
                    failed = false;
                    redrawRequested = true;
                }
                surfaceReady = true;
                cv.notify_all();
                continue;
            }

            if (surface == EGL_NO_SURFACE) {
                // No output surface (backgrounded): consume frames without
                // rendering so the video pipeline does not stall.
                bool consumeFrame = frameAvailable && mpvCtx;
                if (consumeFrame && !contextCurrentOffscreen)
                    contextCurrentOffscreen = makeOffscreenContextCurrent();
                consumeFrame = consumeFrame && contextCurrentOffscreen;
                frameAvailable = false;
                redrawRequested = false;
                resizeRequested = false;
                if (consumeFrame) {
                    lock.unlock();
                    skipFrame();
                    lock.lock();
                }
                continue;
            }

            bool doResize = resizeRequested;
            bool doRender = redrawRequested || frameAvailable || doResize;
            int width = surfaceWidth;
            int height = surfaceHeight;
            resizeRequested = false;
            redrawRequested = false;
            frameAvailable = false;
            lock.unlock();

            if (doResize && window && width > 0 && height > 0)
                ANativeWindow_setBuffersGeometry(window, width, height, nativeFormat);
            if (doRender)
                renderFrame(width, height);

            lock.lock();
        }

        cleanupRenderer();
    }
};

std::mutex g_lifecycle;
Renderer *g_renderer = nullptr;
std::string g_rendererName = "gpu";

void destroyRendererLocked() {
    if (!g_renderer)
        return;
    Renderer *r = g_renderer;
    {
        std::lock_guard<std::mutex> lock(r->mutex);
        r->exitRequested = true;
    }
    r->cv.notify_all();
    if (r->thread.joinable())
        r->thread.join();
    delete r;
    g_renderer = nullptr;
    g_rendererName = "gpu";
}

} // namespace

extern "C" {
    jni_func(void, setRenderer, jboolean gpu_next);
    jni_func(void, attachSurface, jobject surface_);
    jni_func(void, detachSurface);
    jni_func(void, resizeSurface, jint width, jint height);
}

jni_func(void, setRenderer, jboolean gpu_next) {
    std::lock_guard<std::mutex> lock(g_lifecycle);
    if (g_renderer) {
        ALOGW("setRenderer called while renderer is running");
        return;
    }
    g_rendererName = gpu_next ? "gpu-next" : "gpu";
}

jni_func(void, attachSurface, jobject surface_) {
    CHECK_MPV_INIT();

    ANativeWindow *window = ANativeWindow_fromSurface(env, surface_);
    if (!window) {
        ALOGE("invalid surface provided");
        return;
    }
    int width = ANativeWindow_getWidth(window);
    int height = ANativeWindow_getHeight(window);

    std::lock_guard<std::mutex> lifecycle_lock(g_lifecycle);
    if (!g_renderer) {
        g_renderer = new Renderer(g_rendererName);
        g_renderer->start();
    }

    Renderer *r = g_renderer;
    std::unique_lock<std::mutex> lock(r->mutex);
    if (r->pendingWindow)
        ANativeWindow_release(r->pendingWindow);
    r->pendingWindow = window;
    r->surfaceWidth = width;
    r->surfaceHeight = height;
    r->surfaceRequested = true;
    r->detachRequested = false;
    r->surfaceReady = false;
    r->cv.notify_all();
    r->cv.wait(lock, [r] { return r->surfaceReady; });
    if (r->failed)
        ALOGE("Renderer surface setup failed");
}

jni_func(void, detachSurface) {
    std::lock_guard<std::mutex> lifecycle_lock(g_lifecycle);
    if (!g_renderer)
        return;

    Renderer *r = g_renderer;
    std::unique_lock<std::mutex> lock(r->mutex);
    if (r->surfaceDetached)
        return;
    r->detachRequested = true;
    r->surfaceReady = false;
    r->cv.notify_all();
    r->cv.wait(lock, [r] { return r->surfaceDetached; });
}

jni_func(void, resizeSurface, jint width, jint height) {
    std::lock_guard<std::mutex> lifecycle_lock(g_lifecycle);
    if (!g_renderer)
        return;
    if (width <= 0 || height <= 0)
        return;

    Renderer *r = g_renderer;
    {
        std::lock_guard<std::mutex> lock(r->mutex);
        r->surfaceWidth = width;
        r->surfaceHeight = height;
        r->resizeRequested = true;
    }
    r->cv.notify_all();
}

void mpv_renderer_destroy() {
    std::lock_guard<std::mutex> lock(g_lifecycle);
    destroyRendererLocked();
}
