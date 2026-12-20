package com.iec101104.parser;

import android.os.Bundle;
import android.os.Environment;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** 展示内置「模板」文件夹内容，点击可复制到可访问的下载目录。 */
public class TemplatesActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_templates);

        MaterialToolbar toolbar = findViewById(R.id.toolbarTemplates);
        toolbar.setNavigationOnClickListener(v -> finish());

        final List<String> names = new ArrayList<>();
        try {
            String[] assets = getAssets().list("templates");
            if (assets != null) {
                Arrays.sort(assets, new Comparator<String>() {
                    @Override
                    public int compare(String a, String b) {
                        return a.compareTo(b);
                    }
                });
                names.addAll(Arrays.asList(assets));
            }
        } catch (Exception e) {
            Toast.makeText(this, "读取模板失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }

        ListView listView = findViewById(R.id.lvTemplates);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, names);
        listView.setAdapter(adapter);
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                copyTemplate(names.get(position));
            }
        });
    }

    private void copyTemplate(String name) {
        File base = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (base == null) {
            Toast.makeText(this, "外部存储不可用", Toast.LENGTH_LONG).show();
            return;
        }
        File dir = new File(base, "IEC报文解析模板");
        if (!dir.mkdirs() && !dir.isDirectory()) {
            Toast.makeText(this, "无法创建模板目录", Toast.LENGTH_LONG).show();
            return;
        }
        File dst = new File(dir, name);
        try (InputStream in = getAssets().open("templates/" + name);
             OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            Toast.makeText(this, "已复制到：" + dst.getAbsolutePath(), Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "复制失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
