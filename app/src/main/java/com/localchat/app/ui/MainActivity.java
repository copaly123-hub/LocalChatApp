package com.localchat.app.ui;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.localchat.app.R;
import com.localchat.app.llm.ChatEngine;
import com.localchat.app.model.ChatMessage;
import com.localchat.app.model.ModelMeta;
import com.localchat.app.util.ModelImporter;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity {

    private static final int REQ_PICK_ZIP = 1001;
    private static final int REQ_PERM = 1002;

    private ChatEngine engine;
    private RecyclerView recycler;
    private MsgAdapter adapter;
    private EditText input;
    private TextView tvModel, tvStatus;
    private ProgressBar progress;

    private ModelMeta currentModel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        engine = new ChatEngine();

        recycler = findViewById(R.id.recycler);
        input = findViewById(R.id.input);
        tvModel = findViewById(R.id.tvModel);
        tvStatus = findViewById(R.id.tvStatus);
        progress = findViewById(R.id.progress);

        adapter = new MsgAdapter();
        recycler.setLayoutManager(new LinearLayoutManager(this));
        recycler.setAdapter(adapter);

        findViewById(R.id.btnSend).setOnClickListener(v -> send());
        findViewById(R.id.btnImport).setOnClickListener(v -> pickZip());
        findViewById(R.id.btnSwitch).setOnClickListener(v -> showModelList());
        tvModel.setOnClickListener(v -> showModelList());

        checkPerm();
        handleIncomingIntent(getIntent());
        refreshModelLabel();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIncomingIntent(intent);
    }

    /** 处理外部“用本 App 打开 zip”的分享/打开意图 */
    private void handleIncomingIntent(Intent intent) {
        if (intent == null || intent.getData() == null) return;
        Uri uri = intent.getData();
        new AlertDialog.Builder(this)
                .setTitle("导入模型包")
                .setMessage("检测到模型 zip 文件，是否导入？")
                .setPositiveButton("导入", (d, w) -> doImport(uri))
                .setNegativeButton("取消", null)
                .show();
    }

    private void checkPerm() {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_PERM);
            }
        }
    }

    private void pickZip() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("application/zip");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(i, "选择模型 zip"), REQ_PICK_ZIP);
        } catch (Exception e) {
            Toast.makeText(this, "没有找到文件管理器", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_PICK_ZIP && res == RESULT_OK && data != null && data.getData() != null) {
            doImport(data.getData());
        }
    }

    private void doImport(Uri uri) {
        progress.setVisibility(View.VISIBLE);
        tvStatus.setText("正在导入…");
        ModelImporter.importFromUri(this, uri, new ModelImporter.Callback() {
            @Override
            public void onProgress(String stage, int percent) {
                runOnUiThread(() -> tvStatus.setText(stage + " " + percent + "%"));
            }

            @Override
            public void onSuccess(ModelMeta meta) {
                runOnUiThread(() -> {
                    progress.setVisibility(View.GONE);
                    tvStatus.setText("导入成功");
                    Toast.makeText(MainActivity.this,
                            "已导入：" + meta.name, Toast.LENGTH_SHORT).show();
                    currentModel = meta;
                    loadModel(meta);
                });
            }

            @Override
            public void onError(String msg) {
                runOnUiThread(() -> {
                    progress.setVisibility(View.GONE);
                    tvStatus.setText("导入失败");
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("导入失败")
                            .setMessage(msg)
                            .setPositiveButton("确定", null)
                            .show();
                });
            }
        });
    }

    private void showModelList() {
        List<ModelMeta> list = ModelImporter.listModels(this);
        if (list.isEmpty()) {
            Toast.makeText(this, "还没有模型，先导入一个 zip 吧", Toast.LENGTH_SHORT).show();
            pickZip();
            return;
        }
        String[] names = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            names[i] = list.get(i).name;
        }
        new AlertDialog.Builder(this)
                .setTitle("选择模型")
                .setItems(names, (d, which) -> {
                    currentModel = list.get(which);
                    loadModel(currentModel);
                })
                .setNeutralButton("删除当前模型", (d, w) -> {
                    if (currentModel != null) deleteCurrent();
                })
                .show();
    }

    private void deleteCurrent() {
        new AlertDialog.Builder(this)
                .setTitle("删除模型")
                .setMessage("确定删除「" + currentModel.name + "」？")
                .setPositiveButton("删除", (d, w) -> {
                    ModelImporter.deleteRecursive(new java.io.File(currentModel.dirPath));
                    engine.unload();
                    currentModel = null;
                    adapter.clear();
                    refreshModelLabel();
                    tvStatus.setText("已删除");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void loadModel(ModelMeta m) {
        tvStatus.setText("加载中…");
        tvModel.setText(m.name);
        engine.load(m, (ok, info) -> runOnUiThread(() -> {
            if (ok) {
                tvStatus.setText("就绪");
                adapter.addSystem("模型已加载：" + m.name);
            } else {
                tvStatus.setText("加载失败");
                Toast.makeText(MainActivity.this, "加载失败：" + info, Toast.LENGTH_LONG).show();
            }
        }));
    }

    private void send() {
        String text = input.getText().toString().trim();
        if (TextUtils.isEmpty(text)) return;
        if (currentModel == null || !com.localchat.app.llm.LlamaBridge.isLoaded()) {
            Toast.makeText(this, "请先导入并加载模型", Toast.LENGTH_SHORT).show();
            return;
        }
        input.setText("");
        adapter.addUser(text);
        recycler.scrollToPosition(adapter.getItemCount() - 1);
        final int idx = adapter.addAssistant("…");

        engine.send(text, new ChatEngine.ReplyCallback() {
            @Override
            public void onToken(String piece) {
            }

            @Override
            public void onDone(String full) {
                runOnUiThread(() -> {
                    adapter.update(idx, full);
                    recycler.scrollToPosition(adapter.getItemCount() - 1);
                });
            }

            @Override
            public void onError(String msg) {
                runOnUiThread(() -> {
                    adapter.update(idx, "[错误] " + msg);
                    tvStatus.setText("出错");
                });
            }
        });
        tvStatus.setText("生成中…");
    }

    private void refreshModelLabel() {
        List<ModelMeta> list = ModelImporter.listModels(this);
        if (list.isEmpty()) {
            tvModel.setText("未加载模型");
            tvStatus.setText("点 + 导入模型 zip");
        } else {
            currentModel = list.get(0);
            tvModel.setText(currentModel.name);
            tvStatus.setText("点击可切换 / 加载");
        }
    }

    // ============ 聊天列表适配器 ============
    static class MsgAdapter extends RecyclerView.Adapter<MsgAdapter.VH> {
        private final List<Item> items = new ArrayList<>();

        static class Item {
            int role;
            String text;
            Item(int r, String t) {
                role = r;
                text = t;
            }
        }

        static class VH extends RecyclerView.ViewHolder {
            TextView tv;

            VH(View v) {
                super(v);
                tv = v.findViewById(R.id.tvMsg);
            }
        }

        @Override
        public VH onCreateViewHolder(ViewGroup p, int vt) {
            View v = LayoutInflater.from(p.getContext())
                    .inflate(R.layout.item_msg, p, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(VH h, int pos) {
            Item it = items.get(pos);
            h.tv.setText(it.text);
            android.view.ViewGroup.LayoutParams lp = h.tv.getLayoutParams();
            android.widget.FrameLayout.LayoutParams flp =
                    (android.widget.FrameLayout.LayoutParams) lp;
            if (it.role == ChatMessage.ROLE_USER) {
                h.tv.setBackgroundResource(R.drawable.bubble_user);
                h.tv.setTextColor(0xFFFFFFFF);
                flp.gravity = android.view.Gravity.END;
            } else if (it.role == ChatMessage.ROLE_ASSISTANT) {
                h.tv.setBackgroundResource(R.drawable.bubble_ai);
                h.tv.setTextColor(0xFF111111);
                flp.gravity = android.view.Gravity.START;
            } else {
                h.tv.setBackgroundResource(R.drawable.bubble_sys);
                h.tv.setTextColor(0xFF666666);
                flp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
            }
            h.tv.setLayoutParams(flp);
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        int addUser(String s) {
            items.add(new Item(ChatMessage.ROLE_USER, s));
            notifyItemInserted(items.size() - 1);
            return items.size() - 1;
        }

        int addAssistant(String s) {
            items.add(new Item(ChatMessage.ROLE_ASSISTANT, s));
            notifyItemInserted(items.size() - 1);
            return items.size() - 1;
        }

        void addSystem(String s) {
            items.add(new Item(ChatMessage.ROLE_SYSTEM, s));
            notifyItemInserted(items.size() - 1);
        }

        void update(int idx, String s) {
            if (idx >= 0 && idx < items.size()) {
                items.get(idx).text = s;
                notifyItemChanged(idx);
            }
        }

        void clear() {
            items.clear();
            notifyDataSetChanged();
        }
    }
}
