package com.iec101104.parser;

import android.content.Intent;
import android.util.Log;

import com.chaquo.python.android.PyApplication;

/**
 * 继承 Chaquopy 的 PyApplication，自动完成 AndroidPlatform 初始化。
 * 普通 Application 直接调 Python.getInstance() 会抛
 * "Cannot use GenericPlatform on Android" 并导致启动闪退。
 */
public class ParserApp extends PyApplication {
    @Override
    public void onCreate() {
        super.onCreate();  // PyApplication 内部完成 Python.start(AndroidPlatform)

        final Thread.UncaughtExceptionHandler base =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable error) {
                try {
                    String message = Log.getStackTraceString(error);
                    Intent intent = new Intent(getApplicationContext(), CrashActivity.class);
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    intent.putExtra("message", message);
                    startActivity(intent);
                } catch (Throwable ignored) {
                }
                if (base != null) {
                    base.uncaughtException(thread, error);
                }
            }
        });
    }
}
