package org.luca.spotifyvinyl;

import android.graphics.Bitmap;
import android.opengl.GLES30;
import android.opengl.GLUtils;
import android.util.Log;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.HashMap;

import static android.opengl.GLES30.*;

/** Piccole utilità OpenGL ES 3. */
final class Gl {
    static final class Prog {
        final int id;
        private final HashMap<String, Integer> locs = new HashMap<>();
        Prog(int id) { this.id = id; }
        int u(String name) {
            Integer l = locs.get(name);
            if (l == null) { l = glGetUniformLocation(id, name); locs.put(name, l); }
            return l;
        }
        void use() { glUseProgram(id); }
    }

    static int shader(int type, String src) {
        int s = glCreateShader(type);
        glShaderSource(s, src);
        glCompileShader(s);
        int[] ok = new int[1];
        glGetShaderiv(s, GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) {
            String log = glGetShaderInfoLog(s);
            Log.e(Media.TAG, "shader: " + log + "\n" + src);
            throw new RuntimeException("shader: " + log);
        }
        return s;
    }

    static Prog prog(String vs, String fs) {
        int p = glCreateProgram();
        glAttachShader(p, shader(GL_VERTEX_SHADER, vs));
        glAttachShader(p, shader(GL_FRAGMENT_SHADER, fs));
        glLinkProgram(p);
        int[] ok = new int[1];
        glGetProgramiv(p, GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("link: " + glGetProgramInfoLog(p));
        return new Prog(p);
    }

    static FloatBuffer floats(int n) {
        return ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    }

    static int buffer() { int[] b = new int[1]; glGenBuffers(1, b, 0); return b[0]; }

    /** Texture da bitmap (premoltiplicata, come la usa tutto il resto). */
    static int texture(Bitmap b) {
        int[] t = new int[1];
        glGenTextures(1, t, 0);
        glBindTexture(GL_TEXTURE_2D, t[0]);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, b, 0);
        glGenerateMipmap(GL_TEXTURE_2D);
        return t[0];
    }

    static void delete(int tex) { if (tex != 0) glDeleteTextures(1, new int[]{tex}, 0); }

    static void blendPremul() { glEnable(GL_BLEND); glBlendEquation(GL_FUNC_ADD); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA); }

    static boolean hasExt(String name) {
        String e = GLES30.glGetString(GL_EXTENSIONS);
        return e != null && e.contains(name);
    }
}
