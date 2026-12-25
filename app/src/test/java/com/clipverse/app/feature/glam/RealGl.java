package com.clipverse.app.feature.glam;

import android.graphics.Bitmap;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import com.sun.jna.StringArray;
import com.sun.jna.ptr.IntByReference;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/** Test only: Android's OpenGL calls go to the real OpenGL ES driver of the computer, so the camera effects can be looked at without a phone. */
public final class RealGl {
    private static NativeLibrary gl, egl;

    static Function f(String n) { return gl.getFunction(n); }

    /** true = a driver was found and is ready */
    public static boolean start() {
        try {
            if (gl != null) return true;
            egl = NativeLibrary.getInstance("libEGL.so.1"); NativeLibrary g = NativeLibrary.getInstance("libGLESv2.so.2");
            Pointer dpy = (Pointer) egl.getFunction("eglGetDisplay").invoke(Pointer.class, new Object[]{Pointer.NULL});
            if (egl.getFunction("eglInitialize").invokeInt(new Object[]{dpy, null, null}) == 0) return false;
            Memory cfg = new Memory(8); IntByReference n = new IntByReference();
            egl.getFunction("eglChooseConfig").invokeInt(new Object[]{dpy, new int[]{0x3040, 4, 0x3033, 1, 0x3024, 8, 0x3023, 8, 0x3022, 8, 0x3021, 8, 0x3038}, cfg, 1, n});
            Pointer c = cfg.getPointer(0);
            Pointer ctx = (Pointer) egl.getFunction("eglCreateContext").invoke(Pointer.class, new Object[]{dpy, c, null, new int[]{0x3098, 2, 0x3038}});
            Pointer sur = (Pointer) egl.getFunction("eglCreatePbufferSurface").invoke(Pointer.class, new Object[]{dpy, c, new int[]{0x3057, 16, 0x3056, 16, 0x3038}});
            display = dpy; surface = sur; context = ctx;
            if (egl.getFunction("eglMakeCurrent").invokeInt(new Object[]{dpy, sur, sur, ctx}) == 0) return false;
            gl = g; return true;
        } catch (Throwable t) { System.err.println("RealGl: " + t); return false; }
    }

    private static Pointer display, surface, context;

    /** the drawing thread changes: the one real context goes with it */
    static boolean here() {
        if (gl == null && !start()) return false;
        return egl.getFunction("eglMakeCurrent").invokeInt(new Object[]{display, surface, surface, context}) != 0;
    }
    static void away() { egl.getFunction("eglMakeCurrent").invokeInt(new Object[]{display, Pointer.NULL, Pointer.NULL, Pointer.NULL}); }

    static Pointer at(Buffer b, int size) { return b == null ? Pointer.NULL : Native.getDirectBufferPointer(b).share((long) b.position() * size); }

    @Implements(GLES20.class)
    public static class Gles {
        private static void v(String n, Object... a) { f(n).invokeVoid(a); }
        private static int i(String n, Object... a) { return f(n).invokeInt(a); }
        @Implementation protected static int glCreateShader(int t) { return i("glCreateShader", t); }
        @Implementation protected static void glShaderSource(int s, String src) { v("glShaderSource", s, 1, new StringArray(new String[]{src}), null); }
        @Implementation protected static void glCompileShader(int s) { v("glCompileShader", s); }
        @Implementation protected static void glGetShaderiv(int s, int p, int[] r, int o) { IntByReference x = new IntByReference(); v("glGetShaderiv", s, p, x); r[o] = x.getValue(); }
        @Implementation protected static String glGetShaderInfoLog(int s) { byte[] b = new byte[4000]; v("glGetShaderInfoLog", s, 4000, null, b); return Native.toString(b); }
        @Implementation protected static int glCreateProgram() { return i("glCreateProgram"); }
        @Implementation protected static void glAttachShader(int p, int s) { v("glAttachShader", p, s); }
        @Implementation protected static void glLinkProgram(int p) { v("glLinkProgram", p); }
        @Implementation protected static void glGetProgramiv(int s, int p, int[] r, int o) { IntByReference x = new IntByReference(); v("glGetProgramiv", s, p, x); r[o] = x.getValue(); }
        @Implementation protected static String glGetProgramInfoLog(int s) { byte[] b = new byte[4000]; v("glGetProgramInfoLog", s, 4000, null, b); return Native.toString(b); }
        @Implementation protected static void glDeleteShader(int s) { v("glDeleteShader", s); }
        @Implementation protected static void glDeleteProgram(int s) { v("glDeleteProgram", s); }
        @Implementation protected static void glUseProgram(int s) { v("glUseProgram", s); }
        @Implementation protected static int glGetUniformLocation(int p, String n) { return i("glGetUniformLocation", p, n); }
        @Implementation protected static int glGetAttribLocation(int p, String n) { return i("glGetAttribLocation", p, n); }
        @Implementation protected static void glUniform1f(int l, float a) { v("glUniform1f", l, a); }
        @Implementation protected static void glUniform2f(int l, float a, float b) { v("glUniform2f", l, a, b); }
        @Implementation protected static void glUniform3f(int l, float a, float b, float c) { v("glUniform3f", l, a, b, c); }
        @Implementation protected static void glUniform4f(int l, float a, float b, float c, float d) { v("glUniform4f", l, a, b, c, d); }
        @Implementation protected static void glUniform1i(int l, int a) { v("glUniform1i", l, a); }
        @Implementation protected static void glUniformMatrix3fv(int l, int n, boolean t, float[] m, int o) { float[] c = new float[9 * n]; System.arraycopy(m, o, c, 0, c.length); v("glUniformMatrix3fv", l, n, (byte) 0, c); }
        @Implementation protected static void glUniformMatrix4fv(int l, int n, boolean t, float[] m, int o) { float[] c = new float[16 * n]; System.arraycopy(m, o, c, 0, c.length); v("glUniformMatrix4fv", l, n, (byte) 0, c); }
        @Implementation protected static void glActiveTexture(int a) { v("glActiveTexture", a); }
        @Implementation protected static void glBindTexture(int a, int b) { v("glBindTexture", a, b); }
        @Implementation protected static void glGenTextures(int n, int[] r, int o) { IntByReference x = new IntByReference(); v("glGenTextures", 1, x); r[o] = x.getValue(); }
        @Implementation protected static void glGenFramebuffers(int n, int[] r, int o) { IntByReference x = new IntByReference(); v("glGenFramebuffers", 1, x); r[o] = x.getValue(); }
        @Implementation protected static void glTexParameteri(int a, int b, int c) { v("glTexParameteri", a, b, c); }
        @Implementation protected static void glTexImage2D(int a, int b, int c, int d, int e, int f0, int g, int h, Buffer p) { v("glTexImage2D", a, b, c, d, e, f0, g, h, at(p, 1)); }
        @Implementation protected static void glBindFramebuffer(int a, int b) { v("glBindFramebuffer", a, b); }
        @Implementation protected static void glFramebufferTexture2D(int a, int b, int c, int d, int e) { v("glFramebufferTexture2D", a, b, c, d, e); }
        @Implementation protected static int glCheckFramebufferStatus(int a) { return i("glCheckFramebufferStatus", a); }
        @Implementation protected static void glViewport(int a, int b, int c, int d) { v("glViewport", a, b, c, d); }
        @Implementation protected static void glDeleteFramebuffers(int n, int[] r, int o) { v("glDeleteFramebuffers", 1, new IntByReference(r[o])); }
        @Implementation protected static void glDeleteTextures(int n, int[] r, int o) { v("glDeleteTextures", 1, new IntByReference(r[o])); }
        @Implementation protected static void glEnableVertexAttribArray(int a) { v("glEnableVertexAttribArray", a); }
        @Implementation protected static void glDisableVertexAttribArray(int a) { v("glDisableVertexAttribArray", a); }
        @Implementation protected static void glVertexAttribPointer(int a, int n, int t, boolean z, int s, Buffer b) { v("glVertexAttribPointer", a, n, t, (byte) 0, s, at(b, 4)); }
        @Implementation protected static void glDrawArrays(int a, int b, int c) { v("glDrawArrays", a, b, c); }
        @Implementation protected static void glEnable(int a) { v("glEnable", a); }
        @Implementation protected static void glDisable(int a) { v("glDisable", a); }
        @Implementation protected static void glClearColor(float a, float b, float c, float d) { v("glClearColor", a, b, c, d); }
        @Implementation protected static void glClear(int a) { v("glClear", a); }
        @Implementation protected static void glPixelStorei(int a, int b) { v("glPixelStorei", a, b); }
        @Implementation protected static void glReadPixels(int a, int b, int c, int d, int e, int g, Buffer p) { v("glReadPixels", a, b, c, d, e, g, at(p, 1)); }
        @Implementation protected static void glColorMask(boolean a, boolean b, boolean c, boolean d) { v("glColorMask", (byte) (a ? 1 : 0), (byte) (b ? 1 : 0), (byte) (c ? 1 : 0), (byte) (d ? 1 : 0)); }
        @Implementation protected static void glBlendFuncSeparate(int a, int b, int c, int d) { v("glBlendFuncSeparate", a, b, c, d); }
        @Implementation protected static void glGenerateMipmap(int a) { v("glGenerateMipmap", a); }
        @Implementation protected static int glGetError() { return i("glGetError"); }
    }

    /** a page that makes its own context gets the one real context (only one thread at a time) */
    @Implements(android.opengl.EGL14.class)
    public static class Egl {
        private static <T> T make(Class<T> c) { return org.robolectric.util.ReflectionHelpers.callConstructor(c, org.robolectric.util.ReflectionHelpers.ClassParameter.from(long.class, 7L)); }
        @Implementation protected static android.opengl.EGLDisplay eglGetDisplay(int id) { return make(android.opengl.EGLDisplay.class); }
        @Implementation protected static boolean eglInitialize(android.opengl.EGLDisplay d, int[] a, int ao, int[] b, int bo) { return true; }
        @Implementation protected static boolean eglChooseConfig(android.opengl.EGLDisplay d, int[] want, int wo, android.opengl.EGLConfig[] c, int co, int size, int[] n, int no) { c[co] = make(android.opengl.EGLConfig.class); n[no] = 1; return true; }
        @Implementation protected static android.opengl.EGLContext eglCreateContext(android.opengl.EGLDisplay d, android.opengl.EGLConfig c, android.opengl.EGLContext s, int[] a, int o) { return make(android.opengl.EGLContext.class); }
        @Implementation protected static android.opengl.EGLSurface eglCreatePbufferSurface(android.opengl.EGLDisplay d, android.opengl.EGLConfig c, int[] a, int o) { return make(android.opengl.EGLSurface.class); }
        @Implementation protected static boolean eglMakeCurrent(android.opengl.EGLDisplay d, android.opengl.EGLSurface r, android.opengl.EGLSurface w, android.opengl.EGLContext c) { if (c == android.opengl.EGL14.EGL_NO_CONTEXT) { away(); return true; } return here(); }
        @Implementation protected static boolean eglDestroySurface(android.opengl.EGLDisplay d, android.opengl.EGLSurface s) { return true; }
        @Implementation protected static boolean eglDestroyContext(android.opengl.EGLDisplay d, android.opengl.EGLContext c) { return true; }
        @Implementation protected static boolean eglReleaseThread() { return true; }
        @Implementation protected static int eglGetError() { return 0x3000; }
    }

    @Implements(GLUtils.class)
    public static class Utils {
        /** the rows of a picture as Android hands them to OpenGL: first row first, colours already multiplied by alpha */
        @Implementation protected static void texImage2D(int target, int level, Bitmap b, int border) {
            int w = b.getWidth(), h = b.getHeight(); int[] px = new int[w * h]; b.getPixels(px, 0, w, 0, 0, w, h);
            ByteBuffer d = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
            for (int p : px) { int a = p >>> 24; d.put((byte) (((p >> 16) & 255) * a / 255)); d.put((byte) (((p >> 8) & 255) * a / 255)); d.put((byte) ((p & 255) * a / 255)); d.put((byte) a); }
            d.position(0); f("glTexImage2D").invokeVoid(new Object[]{target, level, 0x1908, w, h, 0, 0x1908, 0x1401, at(d, 1)});
        }
    }
}
