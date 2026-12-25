package com.game.elantra;

import android.app.Activity;
import android.content.Context;
import android.graphics.*;
import android.media.*;
import android.opengl.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.nio.*;
import java.util.*;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public class Main extends Activity implements GLSurfaceView.Renderer, View.OnTouchListener {

    private GLSurfaceView glView;
    private float[] carPos = {0, 0, 0};
    private float carYaw = 0, carPitch = 0, carRoll = 0;
    private float speed = 0, rpm = 800;
    private int gear = 0; // 0=P,1=R,2=N,3=D
    private float fuel = 100, engineTemp = 90, odometer = 0;
    private float steering = 0, throttle = 0, brake = 0;
    private boolean engineOn = false, lightsOn = false, handbrake = false;
    private int cameraMode = 0;
    private float timeOfDay = 12; // hours
    private int weather = 0; // 0=clear,1=rain,2=fog
    private float damage = 0;
    private float[] camPos = new float[3], camTarget = new float[3];
    private long lastTime = System.currentTimeMillis();
    private float fps = 60;
    private int frameCount = 0;
    private long fpsTimer = System.currentTimeMillis();

    // Touch zones
    private boolean touchThrottle = false, touchBrake = false;
    private boolean touchLeft = false, touchRight = false;
    private float touchSteerX = 0;
    private boolean draggingSteer = false;
    private float steerDragStart = 0;

    // Sound
    private SoundPool soundPool;
    private int sndEngine, sndBrake, sndHorn, sndStart, sndRain;
    private int engineStream = -1;

    // GL
    private int program;
    private FloatBuffer vertexBuffer, colorBuffer;
    private int mvpMatrixHandle, positionHandle, colorHandle;
    private float[] mvpMatrix = new float[16];
    private float[] projMatrix = new float[16];
    private float[] viewMatrix = new float[16];
    private float[] modelMatrix = new float[16];

    private static final String VS =
        "uniform mat4 uMVPMatrix;" +
        "attribute vec4 vPosition;" +
        "attribute vec4 vColor;" +
        "varying vec4 fColor;" +
        "void main(){" +
        "  gl_Position = uMVPMatrix * vPosition;" +
        "  fColor = vColor;" +
        "}";

    private static final String FS =
        "precision mediump float;" +
        "varying vec4 fColor;" +
        "void main(){" +
        "  gl_FragColor = fColor;" +
        "}";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
            WindowManager.LayoutParams.FLAG_FULLSCREEN);
        glView = new GLSurfaceView(this);
        glView.setEGLContextClientVersion(2);
        glView.setRenderer(this);
        glView.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
        glView.setOnTouchListener(this);
        setContentView(glView);
        initSound();
    }

    private void initSound() {
        AudioAttributes attr = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
        soundPool = new SoundPool.Builder().setMaxStreams(8).setAudioAttributes(attr).build();
        // Generate simple tones procedurally since no raw resources
    }

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        GLES20.glClearColor(0.5f, 0.7f, 1.0f, 1.0f);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glEnable(GLES20.GL_CULL_FACE);
        int vs = loadShader(GLES20.GL_VERTEX_SHADER, VS);
        int fs = loadShader(GLES20.GL_FRAGMENT_SHADER, FS);
        program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, vs);
        GLES20.glAttachShader(program, fs);
        GLES20.glLinkProgram(program);
        positionHandle = GLES20.glGetAttribLocation(program, "vPosition");
        colorHandle = GLES20.glGetAttribLocation(program, "vColor");
        mvpMatrixHandle = GLES20.glGetUniformLocation(program, "uMVPMatrix");
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int w, int h) {
        GLES20.glViewport(0, 0, w, h);
        float ratio = (float) w / h;
        Matrix.frustumM(projMatrix, 0, -ratio, ratio, -1, 1, 1, 1000);
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        long now = System.currentTimeMillis();
        float dt = (now - lastTime) / 1000f;
        lastTime = now;
        if (dt > 0.1f) dt = 0.1f;
        updatePhysics(dt);
        updateCamera();
        renderScene();
        drawHUD();
        frameCount++;
        if (now - fpsTimer > 1000) { fps = frameCount; frameCount = 0; fpsTimer = now; }
    }

    private void updatePhysics(float dt) {
        // Engine
        if (engineOn) {
            float targetRpm = 800 + throttle * 5200;
            if (gear == 1) targetRpm = 800 + Math.abs(speed) * 80;
            rpm += (targetRpm - rpm) * dt * 3f;
            if (rpm < 800) rpm = 800;
            if (rpm > 6500) rpm = 6500;
        } else {
            rpm = 0;
        }

        // Throttle/brake from touch
        float thr = touchThrottle ? 1f : 0f;
        float brk = touchBrake ? 1f : 0f;
        throttle += (thr - throttle) * dt * 8f;
        brake += (brk - brake) * dt * 8f;
        if (throttle < 0) throttle = 0;
        if (brake < 0) brake = 0;

        // Steering
        float steerTarget = 0;
        if (touchLeft) steerTarget = -1f;
        if (touchRight) steerTarget = 1f;
        if (draggingSteer) steerTarget = touchSteerX;
        steering += (steerTarget - steering) * dt * 6f;
        if (steering > 1) steering = 1;
        if (steering < -1) steering = -1;

        // Gear logic
        if (gear == 0) { // P
            speed *= 0.9f;
        } else if (gear == 2) { // N
            speed *= 0.98f;
        }

        // Acceleration
        if (engineOn && gear == 3) { // D
            float accel = throttle * 4.5f - brake * 8f - speed * 0.02f;
            if (speed < 0) accel -= 2f;
            speed += accel * dt;
        } else if (engineOn && gear == 1) { // R
            float accel = throttle * 3f - brake * 8f;
            speed -= accel * dt;
        } else {
            speed *= (1 - 0.5f * dt);
        }

        // Handbrake
        if (handbrake) speed *= (1 - 3f * dt);

        // Max speed
        if (speed > 220) speed = 220;
        if (speed < -60) speed = -60;

        // Steering effect (speed-dependent)
        float steerFactor = 1f - Math.min(Math.abs(speed) / 200f, 0.7f);
        carYaw += steering * steerFactor * speed * dt * 0.05f;

        // Position update
        float rad = (float) Math.toRadians(carYaw);
        carPos[0] += Math.sin(rad) * speed * dt / 3.6f;
        carPos[2] += Math.cos(rad) * speed * dt / 3.6f;

        // Odometer
        odometer += Math.abs(speed) * dt / 3600f;

        // Fuel consumption
        if (engineOn) fuel -= (0.001f + throttle * 0.005f) * dt;
        if (fuel < 0) fuel = 0;

        // Engine temp
        if (engineOn) engineTemp += (throttle * 5 - (engineTemp - 90) * 0.1f) * dt;
        else engineTemp -= (engineTemp - 25) * 0.05f * dt;
        if (engineTemp < 25) engineTemp = 25;

        // Damage from collision (simple boundary)
        if (Math.abs(carPos[0]) > 50 || Math.abs(carPos[2]) > 50) {
            damage += dt * 2;
            if (damage > 100) damage = 100;
            speed *= 0.9f;
        }

        // Time of day
        timeOfDay += dt * 0.5f; // 1 real sec = 0.5 game hour? adjust
        if (timeOfDay > 24) timeOfDay -= 24;

        // Suspension (pitch/roll)
        carPitch = throttle * 2 - brake * 3;
        carRoll = -steering * Math.min(Math.abs(speed) / 100f, 1f) * 3;
    }

    private void updateCamera() {
        float rad = (float) Math.toRadians(carYaw);
        float sinY = (float) Math.sin(rad);
        float cosY = (float) Math.cos(rad);
        switch (cameraMode) {
            case 0: // behind
                camPos[0] = carPos[0] - sinY * 8 + 0;
                camPos[1] = carPos[1] + 3;
                camPos[2] = carPos[2] - cosY * 8;
                camTarget[0] = carPos[0]; camTarget[1] = carPos[1] + 1; camTarget[2] = carPos[2];
                break;
            case 1: // cockpit
                camPos[0] = carPos[0] + sinY * 0.3f;
                camPos[1] = carPos[1] + 1.2f;
                camPos[2] = carPos[2] + cosY * 0.3f;
                camTarget[0] = carPos[0] + sinY * 10;
                camTarget[1] = carPos[1] + 1;
                camTarget[2] = carPos[2] + cosY * 10;
                break;
            case 2: // front
                camPos[0] = carPos[0] + sinY * 6;
                camPos[1] = carPos[1] + 2;
                camPos[2] = carPos[2] + cosY * 6;
                camTarget[0] = carPos[0]; camTarget[1] = carPos[1] + 1; camTarget[2] = carPos[2];
                break;
            case 3: // side
                camPos[0] = carPos[0] + cosY * 8;
                camPos[1] = carPos[1] + 2;
                camPos[2] = carPos[2] - sinY * 8;
                camTarget[0] = carPos[0]; camTarget[1] = carPos[1] + 1; camTarget[2] = carPos[2];
                break;
            case 4: // free orbit
                float orbitAngle = timeOfDay * 15;
                float or = (float) Math.toRadians(orbitAngle);
                camPos[0] = carPos[0] + (float)Math.sin(or) * 12;
                camPos[1] = carPos[1] + 5;
                camPos[2] = carPos[2] + (float)Math.cos(or) * 12;
                camTarget[0] = carPos[0]; camTarget[1] = carPos[1] + 1; camTarget[2] = carPos[2];
                break;
        }
        Matrix.setLookAtM(viewMatrix, 0, camPos[0], camPos[1], camPos[2],
            camTarget[0], camTarget[1], camTarget[2], 0, 1, 0);
    }

    private void renderScene() {
        // Sky color based on time
        float t = timeOfDay;
        float r, g, b;
        if (t < 6 || t > 20) { r=0.05f; g=0.05f; b=0.15f; }
        else if (t < 8) { float f=(t-6)/2; r=0.3f+0.4f*f; g=0.4f+0.3f*f; b=0.7f-0.2f*f; }
        else if (t > 18) { float f=(t-18)/2; r=0.7f-0.4f*f; g=0.7f-0.4f*f; b=0.5f+0.2f*f; }
        else { r=0.5f; g=0.7f; b=1.0f; }
        if (weather == 2) { r*=0.6f; g*=0.6f; b*=0.6f; }
        GLES20.glClearColor(r, g, b, 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);

        GLES20.glUseProgram(program);
        Matrix.setIdentityM(modelMatrix, 0);
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, viewMatrix, 0);

        // Draw ground
        drawGround();
        // Draw road
        drawRoad();
        // Draw buildings
        drawBuildings();
        // Draw car
        drawCar();
        // Draw street lights
        drawStreetLights();
    }

    private void drawGround() {
        float[] verts = {
            -100, 0, -100,  100, 0, -100,  100, 0, 100,  -100, 0, 100
        };
        float[] cols = {
            0.3f,0.5f,0.2f,1,  0.3f,0.5f,0.2f,1,  0.3f,0.5f,0.2f,1,  0.3f,0.5f,0.2f,1
        };
        drawQuad(verts, cols);
    }

    private void drawRoad() {
        // Main road along Z
        float[] verts = {
            -6, 0.01f, -100,  6, 0.01f, -100,  6, 0.01f, 100,  -6, 0.01f, 100
        };
        float[] cols = {
            0.2f,0.2f,0.2f,1,  0.2f,0.2f,0.2f,1,  0.2f,0.2f,0.2f,1,  0.2f,0.2f,0.2f,1
        };
        drawQuad(verts, cols);
        // Center line
        for (int i = -10; i < 10; i++) {
            float z = i * 10;
            float[] lv = { -0.1f, 0.02f, z,  0.1f, 0.02f, z,  0.1f, 0.02f, z+5,  -0.1f, 0.02f, z+5 };
            float[] lc = { 1,1,0,1, 1,1,0,1, 1,1,0,1, 1,1,0,1 };
            drawQuad(lv, lc);
        }
    }

    private void drawBuildings() {
        Random rnd = new Random(42);
        for (int i = 0; i < 20; i++) {
            float x = (i % 2 == 0 ? 1 : -1) * (12 + rnd.nextFloat() * 8);
            float z = -80 + i * 8;
            float h = 5 + rnd.nextFloat() * 15;
            float w = 4 + rnd.nextFloat() * 4;
            float d = 4 + rnd.nextFloat() * 4;
            float[] col = { 0.6f + rnd.nextFloat()*0.2f, 0.5f + rnd.nextFloat()*0.2f, 0.4f + rnd.nextFloat()*0.2f, 1 };
            drawBox(x, 0, z, w, h, d, col);
        }
    }

    private void drawCar() {
        Matrix.setIdentityM(modelMatrix, 0);
        Matrix.translateM(modelMatrix, 0, carPos[0], carPos[1] + 0.5f, carPos[2]);
        Matrix.rotateM(modelMatrix, 0, carYaw, 0, 1, 0);
        Matrix.rotateM(modelMatrix, 0, carPitch, 1, 0, 0);
        Matrix.rotateM(modelMatrix, 0, carRoll, 0, 0, 1);

        float[] mvp = new float[16];
        Matrix.multiplyMM(mvp, 0, mvpMatrix, 0, modelMatrix, 0);
        GLES20.glUniformMatrix4fv(mvpMatrixHandle, 1, false, mvp, 0);

        // Car body (simplified Elantra shape)
        float[] bodyCol = { 0.1f, 0.3f, 0.7f, 1 }; // blue
        drawBoxLocal(0, 0.5f, 0, 1.8f, 0.6f, 4.2f, bodyCol);
        // Cabin
        float[] cabinCol = { 0.05f, 0.15f, 0.4f, 1 };
        drawBoxLocal(0, 1.1f, -0.3f, 1.6f, 0.7f, 2.5f, cabinCol);
        // Wheels
        float[] wheelCol = { 0.1f, 0.1f, 0.1f, 1 };
        drawBoxLocal(-0.9f, 0.2f, 1.3f, 0.3f, 0.4f, 0.6f, wheelCol);
        drawBoxLocal(0.9f, 0.2f, 1.3f, 0.3f, 0.4f, 0.6f, wheelCol);
        drawBoxLocal(-0.9f, 0.2f, -1.3f, 0.3f, 0.4f, 0.6f, wheelCol);
        drawBoxLocal(0.9f, 0.2f, -1.3f, 0.3f, 0.4f, 0.6f, wheelCol);
    }

    private void drawStreetLights() {
        for (int i = -5; i <= 5; i++) {
            float z = i * 15;
            float[] poleCol = { 0.3f, 0.3f, 0.3f, 1 };
            drawBox(8, 0, z, 0.1f, 6, 0.1f, poleCol);
            if (timeOfDay < 6 || timeOfDay > 18) {
                float[] lightCol = { 1, 1, 0.8f, 1 };
                drawBox(8, 6, z, 0.3f, 0.2f, 0.3f, lightCol);
            }
        }
    }

    private void drawBox(float x, float y, float z, float w, float h, float d, float[] col) {
        Matrix.setIdentityM(modelMatrix, 0);
        Matrix.translateM(modelMatrix, 0, x, y + h/2, z);
        float[] mvp = new float[16];
        Matrix.multiplyMM(mvp, 0, mvpMatrix, 0, modelMatrix, 0);
        GLES20.glUniformMatrix4fv(mvpMatrixHandle, 1, false, mvp, 0);
        drawBoxLocal(0, 0, 0, w, h, d, col);
    }

    private void drawBoxLocal(float cx, float cy, float cz, float w, float h, float d, float[] col) {
        float hw = w/2, hh = h/2, hd = d/2;
        float[] v = {
            cx-hw, cy-hh, cz-hd,  cx+hw, cy-hh, cz-hd,  cx+hw, cy+hh, cz-hd,  cx-hw, cy+hh, cz-hd,
            cx-hw, cy-hh, cz+hd,  cx+hw, cy-hh, cz+hd,  cx+hw, cy+hh, cz+hd,  cx-hw, cy+hh, cz+hd
        };
        // 6 faces, 2 triangles each
        int[] idx = {0,1,2, 0,2,3, 4,5,6, 4,6,7, 0,4,7, 0,7,3, 1,5,6, 1,6,2, 3,2,6, 3,6,7, 0,1,5, 0,5,4};
        FloatBuffer vb = ByteBuffer.allocateDirect(idx.length*3*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        for (int i : idx) { vb.put(v[i*3]); vb.put(v[i*3+1]); vb.put(v[i*3+2]); }
        vb.position(0);
        FloatBuffer cb = ByteBuffer.allocateDirect(idx.length*4*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        for (int i = 0; i < idx.length; i++) { cb.put(col[0]); cb.put(col[1]); cb.put(col[2]); cb.put(col[3]); }
        cb.position(0);
        GLES20.glEnableVertexAttribArray(positionHandle);
        GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 0, vb);
        GLES20.glEnableVertexAttribArray(colorHandle);
        GLES20.glVertexAttribPointer(colorHandle, 4, GLES20.GL_FLOAT, false, 0, cb);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, idx.length);
    }

    private void drawQuad(float[] verts, float[] cols) {
        FloatBuffer vb = ByteBuffer.allocateDirect(verts.length*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        vb.put(verts); vb.position(0);
        FloatBuffer cb = ByteBuffer.allocateDirect(cols.length*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        cb.put(cols); cb.position(0);
        GLES20.glEnableVertexAttribArray(positionHandle);
        GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 0, vb);
        GLES20.glEnableVertexAttribArray(colorHandle);
        GLES20.glVertexAttribPointer(colorHandle, 4, GLES20.GL_FLOAT, false, 0, cb);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_FAN, 0, 4);
    }

    private void drawHUD() {
        // HUD drawn via overlay view would be better; here we use GL text via simple approach
        // We'll add a separate TextView overlay in onCreate instead
    }

    private int loadShader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        return s;
    }

    @Override
    public boolean onTouch(View v, MotionEvent e) {
        int w = v.getWidth(), h = v.getHeight();
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_MOVE) {
            touchThrottle = false; touchBrake = false; touchLeft = false; touchRight = false;
            for (int i = 0; i < e.getPointerCount(); i++) {
                float x = e.getX(i), y = e.getY(i);
                // Right side: throttle (top) / brake (bottom)
                if (x > w * 0.75f) {
                    if (y < h * 0.5f) touchThrottle = true;
                    else touchBrake = true;
                }
                // Left side: steering
                if (x < w * 0.25f) {
                    if (y < h * 0.5f) touchLeft = true;
                    else touchRight = true;
                }
                // Center: steer drag
                if (x > w*0.25f && x < w*0.75f) {
                    touchSteerX = (x - w/2f) / (w/4f);
                    if (touchSteerX > 1) touchSteerX = 1;
                    if (touchSteerX < -1) touchSteerX = -1;
                    draggingSteer = true;
                }
            }
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
            touchThrottle = false; touchBrake = false; touchLeft = false; touchRight = false;
            draggingSteer = false; touchSteerX = 0;
        }
        return true;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            // Cycle camera
            cameraMode = (cameraMode + 1) % 5;
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            engineOn = !engineOn;
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            gear = (gear + 1) % 4;
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            gear = (gear + 3) % 4;
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    // Public getters for HUD overlay
    public float getSpeed() { return speed; }
    public float getRpm() { return rpm; }
    public float getFuel() { return fuel; }
    public int getGear() { return gear; }
    public float getEngineTemp() { return engineTemp; }
    public float getOdometer() { return odometer; }
    public boolean isEngineOn() { return engineOn; }
    public int getCameraMode() { return cameraMode; }
    public float getTimeOfDay() { return timeOfDay; }
    public float getDamage() { return damage; }
    public float getFps() { return fps; }
}