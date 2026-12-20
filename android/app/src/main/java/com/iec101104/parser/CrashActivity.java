package com.iec101104.parser;

import android.app.Activity;
import android.os.Bundle;
import android.widget.ScrollView;
import android.widget.TextView;

/** 崩溃信息展示页：把堆栈直接显示在屏幕上，便于排查。 */
public class CrashActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView root = new ScrollView(this);
        TextView text = new TextView(this);
        String message = getIntent().getStringExtra("message");
        if (message == null || message.isEmpty()) {
            message = "未知错误";
        }
        text.setText("应用遇到问题，请把下面的信息发给开发者：\n\n" + message);
        text.setTextSize(12);
        text.setPadding(24, 24, 24, 24);
        text.setTextIsSelectable(true);
        root.addView(text);
        setContentView(root);
        setTitle("错误信息");
    }
}
