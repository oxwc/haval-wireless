package com.google.android.projection.protocol;

public class InputSource implements CarServiceProvider {
    public interface InputInjector {}
    public InputSource(InputInjector injector) {}
    public void setDisplayId(int id) {}
    public void registerTouchScreen(int width, int height, int type) {}
    public void registerKeyCodes(int[] keyCodes) {}
    public synchronized void sendTouchEvent(android.view.MotionEvent ev) {}
    public void sendKeyEvent(android.view.KeyEvent ev) {}
}
