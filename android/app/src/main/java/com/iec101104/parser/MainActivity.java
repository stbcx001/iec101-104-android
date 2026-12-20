package com.iec101104.parser;

import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.google.android.material.appbar.MaterialToolbar;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 首页：选点表 -> 选文件 -> 自动解析 -> 新页面展示结果。 */
public class MainActivity extends AppCompatActivity {

    private static final int REQ_PICK_FILES = 1001;
    private static final int REQ_ADD_TABLE = 1002;
    private static final int REQ_EXPORT = 1003;
    private static final String PREF = "iec_parser";
    private static final String KEY_LAST_HTML = "last_html";
    private static final String KEY_LAST_CSV = "last_csv";
    private static final String KEY_DELETED = "deleted_tables";

    private File tablesDir;
    private File inputDir;
    private final List<File> tables = new ArrayList<>();
    private ArrayAdapter<String> tableAdapter;
    private Spinner spinner;
    private TextView tvTableInfo;
    private TextView tvSelected;
    private TextView tvStatus;
    private Button btnPick;
    private View btnOpenLast;
    private View btnExportHtml;
    private View btnExportCsv;
    private View cardLastResult;
    private ProgressBar progress;
    private String pendingExportSource;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        toolbar.setTitle(R.string.main_title);

        tablesDir = new File(getFilesDir(), "点表");
        inputDir = new File(getCacheDir(), "input");
        if (!tablesDir.mkdirs() && !tablesDir.isDirectory()) {
            toast("无法创建点表目录");
        }
        if (!inputDir.mkdirs() && !inputDir.isDirectory()) {
            toast("无法创建输入目录");
        }
        cleanupStaleCache();

        spinner = findViewById(R.id.spinnerTable);
        tvTableInfo = findViewById(R.id.tvTableInfo);
        tvSelected = findViewById(R.id.tvSelected);
        tvStatus = findViewById(R.id.tvStatus);
        btnPick = findViewById(R.id.btnPickFile);
        btnOpenLast = findViewById(R.id.btnOpenLast);
        btnExportHtml = findViewById(R.id.btnExportHtml);
        btnExportCsv = findViewById(R.id.btnExportCsv);
        cardLastResult = findViewById(R.id.cardLastResult);
        progress = findViewById(R.id.progress);

        copyBuiltinTables();
        refreshTables();

        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                updateTableInfo();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                tvTableInfo.setText("未选择点表");
            }
        });

        btnPick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickFiles();
            }
        });
        btnOpenLast.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openLastResult();
            }
        });
        btnExportHtml.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exportHtml();
            }
        });
        btnExportCsv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exportCsv();
            }
        });
        refreshOpenLast();
    }

    // ---------------------------------------------------------------- 点表管理
    private void copyBuiltinTables() {
        Set<String> deleted = new HashSet<>(
                getSharedPreferences(PREF, MODE_PRIVATE).getStringSet(KEY_DELETED, new HashSet<String>()));
        try {
            String[] names = getAssets().list("tables");
            if (names == null) {
                return;
            }
            for (String name : names) {
                if (deleted.contains(name)) {
                    continue;
                }
                File dst = new File(tablesDir, name);
                if (dst.exists()) {
                    continue;
                }
                try (InputStream in = getAssets().open("tables/" + name);
                     OutputStream out = new FileOutputStream(dst)) {
                    copyStream(in, out);
                }
            }
        } catch (IOException e) {
            toast("内置点表复制失败：" + e.getMessage());
        }
    }

    private void refreshTables() {
        tables.clear();
        File[] files = tablesDir.listFiles(new java.io.FilenameFilter() {
            @Override
            public boolean accept(File dir, String name) {
                return name.toLowerCase().endsWith(".xlsx");
            }
        });
        if (files != null) {
            Arrays.sort(files, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return a.getName().compareTo(b.getName());
                }
            });
            tables.addAll(Arrays.asList(files));
        }
        List<String> names = new ArrayList<>();
        for (File f : tables) {
            names.add(f.getName().replaceAll("\\.xlsx$", ""));
        }
        if (names.isEmpty()) {
            names.add("（无点表，请用右上角菜单添加）");
        }
        tableAdapter = new ArrayAdapter<>(this,
                R.layout.spinner_item, names);
        tableAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(tableAdapter);
        updateTableInfo();
    }

    private void updateTableInfo() {
        int pos = spinner.getSelectedItemPosition();
        if (pos < 0 || pos >= tables.size()) {
            tvTableInfo.setText("未找到可用点表");
            return;
        }
        File f = tables.get(pos);
        tvTableInfo.setText("已选：" + f.getName() + "　（" + (f.length() / 1024) + " KB）");
    }

    /**
     * 删除点表：使用自定义对话框 + 自带 CheckBox 的 ListView。
     * 系统 setMultiChoiceItems 在部分主题下会把条目渲染成空白，无法勾选，故自绘。
     */
    private void showDeleteDialog() {
        if (tables.isEmpty()) {
            toast("当前没有点表");
            return;
        }

        final boolean[] checked = new boolean[tables.size()];
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_delete_table, null);
        ListView listView = content.findViewById(R.id.lvDeleteTables);
        listView.setAdapter(new DeleteTableAdapter(checked));

        new AlertDialog.Builder(this)
                .setTitle("删除点表")
                .setView(content)
                .setPositiveButton("删除", (dialog, which) -> {
                    SharedPreferences sp = getSharedPreferences(PREF, MODE_PRIVATE);
                    Set<String> deleted = new HashSet<>(sp.getStringSet(KEY_DELETED, new HashSet<String>()));
                    int n = 0;
                    for (int i = 0; i < checked.length; i++) {
                        if (checked[i]) {
                            File f = tables.get(i);
                            String name = f.getName();
                            if (f.delete()) {
                                n++;
                            }
                            deleted.add(name);
                        }
                    }
                    sp.edit().putStringSet(KEY_DELETED, deleted).apply();
                    refreshTables();
                    toast(n > 0 ? "已删除 " + n + " 份点表" : "未勾选任何点表");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 删除对话框的点表列表：整行可点击切换勾选。 */
    private class DeleteTableAdapter extends BaseAdapter {
        private final boolean[] checked;

        DeleteTableAdapter(boolean[] checked) {
            this.checked = checked;
        }

        @Override
        public int getCount() {
            return tables.size();
        }

        @Override
        public Object getItem(int position) {
            return tables.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView;
            if (row == null) {
                row = LayoutInflater.from(MainActivity.this)
                        .inflate(R.layout.item_delete_table, parent, false);
            }
            CheckBox cb = row.findViewById(R.id.cbDelete);
            TextView tv = row.findViewById(R.id.tvTableName);
            cb.setChecked(checked[position]);
            tv.setText(tables.get(position).getName());
            row.setOnClickListener(v -> {
                checked[position] = !checked[position];
                cb.setChecked(checked[position]);
            });
            return row;
        }
    }

    // ---------------------------------------------------------------- 文件选择 / 解析
    private void pickFiles() {
        int pos = spinner.getSelectedItemPosition();
        if (pos < 0 || pos >= tables.size()) {
            toast("请先选择点表");
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(intent, REQ_PICK_FILES);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) {
            return;
        }
        if (requestCode == REQ_EXPORT) {
            exportTo(data.getData());
            return;
        }
        if (requestCode == REQ_PICK_FILES) {
            cleanupInputDir();
            List<String> paths = new ArrayList<>();
            ClipData clip = data.getClipData();
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) {
                    try {
                        paths.add(copyUri(clip.getItemAt(i).getUri(), inputDir, "in"));
                    } catch (IOException e) {
                        toast("复制文件失败：" + e.getMessage());
                    }
                }
            } else if (data.getData() != null) {
                try {
                    paths.add(copyUri(data.getData(), inputDir, "in"));
                } catch (IOException e) {
                    toast("复制文件失败：" + e.getMessage());
                }
            }
            if (paths.isEmpty()) {
                toast("未获取到文件");
                return;
            }
            int pos = spinner.getSelectedItemPosition();
            if (pos < 0 || pos >= tables.size()) {
                toast("请先选择点表");
                return;
            }
            tvSelected.setText("已选择 " + paths.size() + " 个文件，开始解析…");
            new ParseTask().execute(tables.get(pos).getAbsolutePath(),
                    paths.toArray(new String[0]));
        } else if (requestCode == REQ_ADD_TABLE) {
            Uri uri = data.getData();
            if (uri == null) {
                return;
            }
            try {
                String name = displayName(uri);
                if (name == null || name.isEmpty()) {
                    name = "自定义点表.xlsx";
                }
                if (!name.toLowerCase().endsWith(".xlsx")) {
                    name = name + ".xlsx";
                }
                copyUriTo(uri, new File(tablesDir, name));
                refreshTables();
                toast("已添加点表：" + name);
            } catch (IOException e) {
                toast("添加点表失败：" + e.getMessage());
            }
        }
    }

    private class ParseTask extends AsyncTask<Object, Void, String> {
        private File outDir;

        @Override
        protected void onPreExecute() {
            progress.setVisibility(View.VISIBLE);
            btnPick.setEnabled(false);
            tvStatus.setText("正在解析，全量数据（含心跳帧）…");
        }

        @Override
        protected String doInBackground(Object... params) {
            try {
                String tablePath = (String) params[0];
                String[] inputs = (String[]) params[1];
                outDir = new File(getCacheDir(), "report_" + System.currentTimeMillis());
                if (!outDir.mkdirs() && !outDir.isDirectory()) {
                    return "{\"ok\":false,\"error\":\"无法创建输出目录\"}";
                }
                PyObject bridge = Python.getInstance().getModule("iec_bridge");
                return bridge.callAttr("parse_files", tablePath, inputs,
                        outDir.getAbsolutePath()).toString();
            } catch (Throwable e) {
                return "{\"ok\":false,\"error\":" + JSONObject.quote(String.valueOf(e)) + "}";
            }
        }

        @Override
        protected void onPostExecute(String json) {
            progress.setVisibility(View.GONE);
            btnPick.setEnabled(true);
            cleanupInputDir();   // 解析完成（无论成功失败），临时输入文件不再需要
            try {
                JSONObject o = new JSONObject(json);
                if (!o.optBoolean("ok", false)) {
                    deleteRecursive(outDir);
                    tvStatus.setText("解析失败");
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("解析失败")
                            .setMessage(o.optString("error") + "\n" + o.optString("trace", ""))
                            .setPositiveButton("确定", null)
                            .show();
                    return;
                }
                String html = o.getString("html");
                String csv = o.optString("csv", "");
                SharedPreferences.Editor edit = getSharedPreferences(PREF, MODE_PRIVATE).edit();
                edit.putString(KEY_LAST_HTML, html);
                if (!csv.isEmpty() && new File(csv).isFile()) {
                    edit.putString(KEY_LAST_CSV, csv);
                } else {
                    edit.remove(KEY_LAST_CSV);
                }
                edit.apply();
                // 只保留本次解析结果，清理历史报告目录，避免缓存越积越多
                cleanupOldReports(new File(html).getParentFile());
                String summary = "帧 " + o.getInt("frames")
                        + " · 信息体 " + o.getInt("objects")
                        + " · 错误 " + o.getInt("errors")
                        + " · 告警 " + o.getInt("warnings");
                tvStatus.setText("解析完成：" + summary);
                tvSelected.setText("已选择 " + o.getJSONArray("files").length() + " 个文件");
                refreshOpenLast();
                Intent intent = new Intent(MainActivity.this, ResultActivity.class);
                intent.putExtra("html", html);
                intent.putExtra("summary", summary);
                startActivity(intent);
            } catch (Exception e) {
                tvStatus.setText("解析结果读取失败：" + e.getMessage());
            }
        }
    }

    // ---------------------------------------------------------------- 缓存清理
    /** 启动时清理：只保留「上次解析结果」对应的报告目录，并清空临时输入目录。 */
    private void cleanupStaleCache() {
        SharedPreferences sp = getSharedPreferences(PREF, MODE_PRIVATE);
        String lastHtml = sp.getString(KEY_LAST_HTML, "");
        File keep = null;
        if (!lastHtml.isEmpty()) {
            File f = new File(lastHtml);
            File parent = f.getParentFile();
            if (f.isFile() && parent != null && parent.getName().startsWith("report_")) {
                keep = parent;
            }
        }
        cleanupOldReports(keep);
        cleanupInputDir();
        if (keep == null && !lastHtml.isEmpty()) {
            sp.edit().remove(KEY_LAST_HTML).remove(KEY_LAST_CSV).apply();
        }
    }

    private void cleanupOldReports(File keepDir) {
        File[] children = getCacheDir().listFiles();
        if (children == null) {
            return;
        }
        for (File f : children) {
            if (!f.isDirectory() || !f.getName().startsWith("report_")) {
                continue;
            }
            if (keepDir != null && f.getAbsolutePath().equals(keepDir.getAbsolutePath())) {
                continue;
            }
            deleteRecursive(f);
        }
    }

    private void cleanupInputDir() {
        File[] files = inputDir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            deleteRecursive(f);
        }
    }

    private void deleteRecursive(File f) {
        if (f == null || !f.exists()) {
            return;
        }
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) {
                    deleteRecursive(c);
                }
            }
        }
        f.delete();
    }

    private void openLastResult() {
        String html = getSharedPreferences(PREF, MODE_PRIVATE).getString(KEY_LAST_HTML, "");
        if (html.isEmpty() || !new File(html).isFile()) {
            toast("还没有解析结果");
            return;
        }
        Intent intent = new Intent(this, ResultActivity.class);
        intent.putExtra("html", html);
        intent.putExtra("summary", "上次解析结果");
        startActivity(intent);
    }

    private void refreshOpenLast() {
        SharedPreferences sp = getSharedPreferences(PREF, MODE_PRIVATE);
        String html = sp.getString(KEY_LAST_HTML, "");
        boolean hasHtml = !html.isEmpty() && new File(html).isFile();
        cardLastResult.setVisibility(hasHtml ? View.VISIBLE : View.GONE);
        if (!hasHtml) {
            return;
        }
        btnOpenLast.setVisibility(View.VISIBLE);
        btnExportHtml.setVisibility(View.VISIBLE);
        String csv = sp.getString(KEY_LAST_CSV, "");
        boolean hasCsv = !csv.isEmpty() && new File(csv).isFile();
        btnExportCsv.setVisibility(hasCsv ? View.VISIBLE : View.GONE);
    }

    // ---------------------------------------------------------------- 导出
    private void exportHtml() {
        String html = getSharedPreferences(PREF, MODE_PRIVATE).getString(KEY_LAST_HTML, "");
        File src = new File(html);
        if (!src.isFile()) {
            toast("还没有解析结果，请先解析一次");
            return;
        }
        startExport(src, "IEC101_104解析结果_" + stamp() + ".html", "text/html");
    }

    private void exportCsv() {
        String csv = getSharedPreferences(PREF, MODE_PRIVATE).getString(KEY_LAST_CSV, "");
        File src = new File(csv);
        if (!src.isFile()) {
            toast("还没有 CSV 结果，请重新解析一次");
            return;
        }
        startExport(src, "IEC101_104解析结果_" + stamp() + ".csv", "text/csv");
    }

    private void startExport(File src, String suggestedName, String mime) {
        pendingExportSource = src.getAbsolutePath();
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(mime);
        intent.putExtra(Intent.EXTRA_TITLE, suggestedName);
        try {
            startActivityForResult(intent, REQ_EXPORT);
        } catch (Exception e) {
            toast("无法打开保存界面：" + e.getMessage());
        }
    }

    private void exportTo(Uri uri) {
        if (uri == null || pendingExportSource == null) {
            return;
        }
        File src = new File(pendingExportSource);
        if (!src.isFile()) {
            toast("导出源文件不存在，请重新解析");
            return;
        }
        try (InputStream in = new FileInputStream(src);
             OutputStream out = getContentResolver().openOutputStream(uri)) {
            if (out == null) {
                toast("无法写入目标文件");
                return;
            }
            copyStream(in, out);
            toast("已导出：" + uri.getLastPathSegment());
        } catch (Exception e) {
            toast("导出失败：" + e.getMessage());
        }
    }

    private String stamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
    }

    // ---------------------------------------------------------------- 菜单
    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_add_table) {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            startActivityForResult(intent, REQ_ADD_TABLE);
            return true;
        }
        if (id == R.id.action_delete_table) {
            showDeleteDialog();
            return true;
        }
        if (id == R.id.action_templates) {
            startActivity(new Intent(this, TemplatesActivity.class));
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    // ---------------------------------------------------------------- 工具
    private String copyUri(Uri uri, File dir, String prefix) throws IOException {
        String name = displayName(uri);
        if (name == null || name.isEmpty()) {
            name = "file";
        }
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        File dst = new File(dir, prefix + "_" + name);
        copyUriTo(uri, dst);
        return dst.getAbsolutePath();
    }

    private void copyUriTo(Uri uri, File dst) throws IOException {
        try (InputStream in = getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(dst)) {
            copyStream(in, out);
        }
    }

    private void copyStream(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
    }

    private String displayName(Uri uri) {
        Cursor cursor = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
        if (cursor != null) {
            try {
                if (cursor.moveToFirst()) {
                    int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (idx >= 0) {
                        return cursor.getString(idx);
                    }
                }
            } finally {
                cursor.close();
            }
        }
        return uri.getLastPathSegment();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }
}
