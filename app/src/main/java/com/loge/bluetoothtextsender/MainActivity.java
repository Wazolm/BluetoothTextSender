package com.loge.bluetoothtextsender;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup; // 【新增】解决 ViewGroup 报错
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import android.text.Editable;
import android.text.TextWatcher;
import android.widget.TextView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

// 【新增】告诉 IDE 忽略权限静态检查报错，因为我们已经在运行时动态申请了
@SuppressLint("MissingPermission")
public class MainActivity extends AppCompatActivity {

    // 标准 SPP（串口）服务的 UUID，与 Windows 端 BluetoothService.SerialPort 完全一致
    private static final UUID SPP_UUID =
            UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    private static final int REQ_PERMISSION = 100;

    private BluetoothAdapter bluetoothAdapter;
    private final List<BluetoothDevice> pairedDevices = new ArrayList<>();
    private BluetoothDevice selectedDevice;

    private ListView listDevices;
    private SwipeRefreshLayout swipeRefresh;
    private TextView tvCharCount;
    private EditText editText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        listDevices = findViewById(R.id.list_devices);
        editText = findViewById(R.id.edit_text);
        Button btnSend = findViewById(R.id.btn_send);

        // 初始化下拉刷新和字数统计
        swipeRefresh = findViewById(R.id.swipe_refresh);
        tvCharCount = findViewById(R.id.tv_char_count);

        // 设置下拉刷新监听器
        swipeRefresh.setOnRefreshListener(() -> {
            loadPairedDevices(); // 重新加载设备列表
            swipeRefresh.setRefreshing(false); // 加载完停止转圈
        });

        // 字数统计监听器
        editText.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                int length = s.length();
                tvCharCount.setText(length + " / 1000");
                if (length >= 1000) {
                    tvCharCount.setTextColor(getColor(android.R.color.holo_red_dark));
                } else {
                    tvCharCount.setTextColor(getColor(android.R.color.darker_gray));
                }
            }
            @Override
            public void afterTextChanged(Editable s) {}
        });

        // 设置列表为单选模式
        listDevices.setChoiceMode(ListView.CHOICE_MODE_SINGLE);

        bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();

        // 点击列表项选择目标电脑
        listDevices.setOnItemClickListener((parent, view, position, id) -> {
            selectedDevice = pairedDevices.get(position);
            // 使当前项变成选中高亮状态
            listDevices.setItemChecked(position, true);
        });

        // 点击按钮：先检查权限，再发送
        btnSend.setOnClickListener(v -> {
            if (checkAndRequestPermissions()) {
                sendText();
            }
        });

        // 首次进入时请求权限
        checkAndRequestPermissions();
    }

    private boolean checkAndRequestPermissions() {
        List<String> needed = new ArrayList<>();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) { // Android 12+
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.BLUETOOTH_SCAN);
            }
        } else { // Android 11 及以下
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
            }
        }

        if (!needed.isEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toArray(new String[0]), REQ_PERMISSION);
            return false;
        }
        loadPairedDevices();
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSION) {
            boolean allGranted = true;
            for (int result : grantResults) {
                if (result != PackageManager.PERMISSION_GRANTED) {
                    allGranted = false;
                    break;
                }
            }
            if (allGranted) {
                loadPairedDevices();
            } else {
                Toast.makeText(this, "需要蓝牙权限才能正常使用（Android 12+ 需要“附近设备”权限）", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void loadPairedDevices() {
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled()) {
            Toast.makeText(this, "请先在系统设置中开启蓝牙", Toast.LENGTH_LONG).show();
            return;
        }

        Set<BluetoothDevice> bonded = bluetoothAdapter.getBondedDevices();
        pairedDevices.clear();
        pairedDevices.addAll(bonded);

        // 注意：这里将传入的 layout 参数改为了 0，因为我们在 getView 中自己执行了 inflate
        ArrayAdapter<BluetoothDevice> adapter = new ArrayAdapter<BluetoothDevice>(
                this, 0, pairedDevices) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                if (convertView == null) {
                    convertView = getLayoutInflater().inflate(R.layout.item_device, parent, false);
                }
                BluetoothDevice device = getItem(position);
                TextView tvName = convertView.findViewById(R.id.tv_device_name);
                TextView tvAddress = convertView.findViewById(R.id.tv_device_address);

                if (device != null) {
                    // 这里可能会提示 Call requires permission...，但因为我们在类名上方加了 @SuppressLint("MissingPermission")，所以不会再标红
                    String name = device.getName();
                    if (name == null || name.isEmpty()) {
                        name = "未知设备";
                    }
                    tvName.setText(name);
                    tvAddress.setText(device.getAddress());
                }
                return convertView;
            }
        };
        listDevices.setAdapter(adapter);

        if (pairedDevices.isEmpty()) {
            Toast.makeText(this,
                    "没有已配对的设备。请先在系统蓝牙设置中与电脑配对。",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void sendText() {
        if (selectedDevice == null) {
            Toast.makeText(this, "请先在列表中选择目标电脑", Toast.LENGTH_SHORT).show();
            return;
        }

        String text = editText.getText().toString().trim();
        if (text.isEmpty()) {
            Toast.makeText(this, "请输入要发送的文本", Toast.LENGTH_SHORT).show();
            return;
        }

        if (text.length() > 1000) {
            Toast.makeText(this, "文本过长，请分批次发送", Toast.LENGTH_SHORT).show();
            return;
        }

        bluetoothAdapter.cancelDiscovery();

        new Thread(() -> {
            BluetoothSocket socket = null;
            try {
                socket = selectedDevice.createRfcommSocketToServiceRecord(SPP_UUID);
                socket.connect();

                OutputStream out = socket.getOutputStream();
                String safeText = text.replace("\n", "\\n");
                String payload = safeText + "\r\n";
                out.write(payload.getBytes("UTF-8"));
                out.flush();

                runOnUiThread(() ->
                        Toast.makeText(MainActivity.this, "发送成功", Toast.LENGTH_SHORT).show());

            } catch (Exception e) {
                final String msg = e.getMessage() != null ? e.getMessage() : e.toString();
                runOnUiThread(() ->
                        Toast.makeText(MainActivity.this,
                                "连接或发送失败：" + msg, Toast.LENGTH_LONG).show());
            } finally {
                if (socket != null) {
                    try {
                        socket.close();
                    } catch (Exception ignored) {
                    }
                }
            }
        }).start();
    }
}