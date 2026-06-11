package com.example.ptfg_lrf;

import android.Manifest;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.location.Location;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.common.util.concurrent.ListenableFuture;
import com.hoho.android.usbserial.driver.CdcAcmSerialDriver;
import com.hoho.android.usbserial.driver.Ch34xSerialDriver;
import com.hoho.android.usbserial.driver.Cp21xxSerialDriver;
import com.hoho.android.usbserial.driver.FtdiSerialDriver;
import com.hoho.android.usbserial.driver.ProbeTable;
import com.hoho.android.usbserial.driver.ProlificSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialPort;
import com.hoho.android.usbserial.driver.UsbSerialProber;
import com.hoho.android.usbserial.util.SerialInputOutputManager;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;

public class MainActivity extends AppCompatActivity
        implements SerialInputOutputManager.Listener, SensorEventListener {

    private static final String TAG = "PTFG_LRF";
    private static final String ACTION_USB_PERMISSION = "com.example.ptfg_lrf.USB_PERMISSION";
    private static final int PERMISSIONS_REQUEST_CODE = 100;

    // Retry disconnected USB every 1.5 s
    private static final long USB_SCAN_INTERVAL_MS = 1500;
    // Warn if no data arrives within 5 s of connection
    private static final long NO_DATA_TIMEOUT_MS = 5000;

    // ─── USB ─────────────────────────────────────────────────────────────────
    private UsbManager usbManager;
    private UsbSerialPort usbSerialPort;
    private SerialInputOutputManager usbIoManager;
    private boolean connected = false;
    private UsbDevice activeUsbDevice;

    // ─── Handlers ────────────────────────────────────────────────────────────
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final Runnable usbScanRunnable = new Runnable() {
        @Override public void run() {
            if (!connected) {
                scanAndConnect();
                mainHandler.postDelayed(this, USB_SCAN_INTERVAL_MS);
            }
        }
    };

    private final Runnable noDataTimeoutRunnable = () -> {
        if (connected) {
            log("⚠ No response from LRF after 5 s. Check hardware:");
            log("  1. PWR_EN pin → 3.3V HIGH (module will be silent if LOW)");
            log("  2. TX/RX not swapped (PTFG TX → converter RX)");
            log("  3. VIN = 3.3V (NOT 5V — will damage module)");
            log("  4. Aim LRF at a solid surface within range");
            setStatus("LRF connected — check wiring / aim at target");
        }
    };

    // ─── Sensors ─────────────────────────────────────────────────────────────
    private SensorManager sensorManager;
    private Sensor rotationVectorSensor;
    private Sensor accelerometerSensor;
    private Sensor magneticFieldSensor;
    private Sensor gyroscopeSensor;
    private final float[] gravity = new float[3];
    private final float[] geomagnetic = new float[3];
    private boolean hasGravity, hasGeomagnetic;

    // ─── Location ────────────────────────────────────────────────────────────
    private FusedLocationProviderClient fusedLocationClient;
    private LocationCallback locationCallback;
    private Location userLocation;

    // ─── State ───────────────────────────────────────────────────────────────
    private float currentHeading = 0f;
    private float currentPitch   = 0f;
    private float currentRoll    = 0f;
    private double lastDistanceMeters = Double.NaN;

    // Log throttling — prevent flooding the trace panel at 10 Hz
    private long lastRangeLogMs    = 0;
    private long lastNoTargetLogMs = 0;
    private long lastCrcFailLogMs  = 0;
    private int  crcFailCount      = 0;
    private static final long RANGE_LOG_INTERVAL_MS    = 1000; // log range once per second
    private static final long NO_TARGET_LOG_INTERVAL_MS = 3000; // log "no target" every 3 s
    private static final long CRC_FAIL_LOG_INTERVAL_MS  = 2000; // log CRC failures every 2 s

    // ─── Packet buffer ───────────────────────────────────────────────────────
    private final List<Byte> serialBuffer = new ArrayList<>();
    private int discardedByteCount = 0;

    // ─── UI ──────────────────────────────────────────────────────────────────
    private PreviewView viewFinder;
    private TextView statusTextView;
    private TextView distanceValue;
    private TextView userLocationText;
    private TextView userAltitudeText;
    private TextView targetLocationText;
    private TextView sensorText;
    private TextView gyroText;
    private TextView horizontalDistanceText;
    private TextView rawDataTextView;
    private Button scanButton;

    private boolean usbReceiverRegistered;

    // ─── USB Broadcast Receiver ──────────────────────────────────────────────
    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);

            if (ACTION_USB_PERMISSION.equals(action)) {
                boolean granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                if (granted && device != null) {
                    log("USB permission granted: " + vidPid(device));
                    openSerialPort(device);
                } else {
                    setStatus("USB permission denied — tap SCAN USB to retry");
                }
                return;
            }

            if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action) && device != null) {
                log("USB attached: " + vidPid(device));
                connectToDevice(device);
                return;
            }

            if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action) && device != null) {
                if (activeUsbDevice != null
                        && device.getDeviceId() == activeUsbDevice.getDeviceId()) {
                    log("USB detached");
                    setStatus("LRF disconnected");
                    resetDistanceDisplay();
                    disconnect();
                    startPeriodicUsbScan();
                }
            }
        }
    };

    // ─── Lifecycle ───────────────────────────────────────────────────────────

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        initUi();
        initSensors();
        registerUsbReceiver();
        checkPermissionsAndStart();
        processLaunchIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        processLaunchIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerSensorListeners();
        if (!connected) startPeriodicUsbScan();
    }

    @Override
    protected void onPause() {
        super.onPause();
        sensorManager.unregisterListener(this);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mainHandler.removeCallbacksAndMessages(null);
        if (locationCallback != null)
            fusedLocationClient.removeLocationUpdates(locationCallback);
        if (usbReceiverRegistered) {
            unregisterReceiver(usbReceiver);
            usbReceiverRegistered = false;
        }
        disconnect();
    }

    // ─── Init ────────────────────────────────────────────────────────────────

    private void initUi() {
        viewFinder             = findViewById(R.id.viewFinder);
        statusTextView         = findViewById(R.id.statusTextView);
        distanceValue          = findViewById(R.id.distanceValue);
        userLocationText       = findViewById(R.id.userLocationText);
        userAltitudeText       = findViewById(R.id.userAltitudeText);
        targetLocationText     = findViewById(R.id.targetLocationText);
        sensorText             = findViewById(R.id.sensorText);
        gyroText               = findViewById(R.id.gyroText);
        horizontalDistanceText = findViewById(R.id.horizontalDistanceText);
        rawDataTextView        = findViewById(R.id.rawDataTextView);
        scanButton             = findViewById(R.id.scanButton);

        usbManager = (UsbManager) getSystemService(Context.USB_SERVICE);
        scanButton.setOnClickListener(v -> { log("Manual scan…"); scanAndConnect(); });

        setStatus("Initializing…");
        resetDistanceDisplay();
        userLocationText.setText("User: waiting for GPS");
        userAltitudeText.setText("Alt: ---  |  Acc: ---");
        sensorText.setText("Hdg: ---°  |  Pitch: ---°  |  Roll: ---°");
        gyroText.setText("Gyro: ---");
        log("App started — scanning for LRF via OTG");
    }

    private void resetDistanceDisplay() {
        distanceValue.setText("--- m");
        horizontalDistanceText.setText("Horizontal: ---");
        targetLocationText.setText("Target: waiting for range");
    }

    private void initSensors() {
        sensorManager        = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        rotationVectorSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        accelerometerSensor  = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        magneticFieldSensor  = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
        gyroscopeSensor      = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        fusedLocationClient  = LocationServices.getFusedLocationProviderClient(this);
    }

    private void registerSensorListeners() {
        if (rotationVectorSensor != null) {
            sensorManager.registerListener(this, rotationVectorSensor, SensorManager.SENSOR_DELAY_UI);
        } else {
            if (accelerometerSensor != null)
                sensorManager.registerListener(this, accelerometerSensor, SensorManager.SENSOR_DELAY_UI);
            if (magneticFieldSensor != null)
                sensorManager.registerListener(this, magneticFieldSensor, SensorManager.SENSOR_DELAY_UI);
        }
        if (gyroscopeSensor != null)
            sensorManager.registerListener(this, gyroscopeSensor, SensorManager.SENSOR_DELAY_UI);
    }

    private void registerUsbReceiver() {
        IntentFilter f = new IntentFilter();
        f.addAction(ACTION_USB_PERMISSION);
        f.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        f.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(usbReceiver, f, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(usbReceiver, f);
        }
        usbReceiverRegistered = true;
    }

    private void checkPermissionsAndStart() {
        String[] perms = {Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION};
        if (!hasPermissions(perms)) {
            ActivityCompat.requestPermissions(this, perms, PERMISSIONS_REQUEST_CODE);
        } else {
            startCamera();
            startLocationUpdates();
        }
    }

    private boolean hasPermissions(String[] perms) {
        for (String p : perms)
            if (ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED)
                return false;
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int code, @NonNull String[] perms, @NonNull int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == PERMISSIONS_REQUEST_CODE) {
            if (hasPermissions(new String[]{Manifest.permission.CAMERA,
                    Manifest.permission.ACCESS_FINE_LOCATION})) {
                checkPermissionsAndStart();
            } else {
                setStatus("Camera and GPS permissions required");
            }
        }
    }

    private void processLaunchIntent(Intent intent) {
        if (intent == null) return;
        if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(intent.getAction())) {
            UsbDevice dev = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
            if (dev != null) { connectToDevice(dev); return; }
        }
        startPeriodicUsbScan();
    }

    // ─── USB Scan ────────────────────────────────────────────────────────────

    private void startPeriodicUsbScan() {
        mainHandler.removeCallbacks(usbScanRunnable);
        mainHandler.post(usbScanRunnable);
    }

    private void stopPeriodicUsbScan() {
        mainHandler.removeCallbacks(usbScanRunnable);
    }

    private void scanAndConnect() {
        Collection<UsbDevice> all = usbManager.getDeviceList().values();

        if (all.isEmpty()) {
            setStatus("No USB device — connect LRF via OTG cable");
            log("Scan: 0 devices found");
            return;
        }

        StringBuilder sb = new StringBuilder("Scan: " + all.size() + " USB device(s)\n");
        for (UsbDevice d : all) {
            sb.append("  ").append(vidPid(d))
              .append(" cls=").append(d.getDeviceClass())
              .append('/').append(d.getDeviceSubclass())
              .append('\n');
        }
        log(sb.toString().trim());

        // Prefer a driver-matched device
        List<UsbSerialDriver> drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager);
        if (!drivers.isEmpty()) {
            connectToDevice(drivers.get(0).getDevice());
            return;
        }

        // Fallback: try first device with all driver types
        UsbDevice first = all.iterator().next();
        setStatus("USB found (" + vidPid(first) + ") — connecting…");
        connectToDevice(first);
    }

    // ─── USB Connection ──────────────────────────────────────────────────────

    private void connectToDevice(UsbDevice device) {
        if (device == null) return;
        if (connected && activeUsbDevice != null
                && device.getDeviceId() == activeUsbDevice.getDeviceId()) return;

        if (usbManager.hasPermission(device)) {
            openSerialPort(device);
            return;
        }

        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getBroadcast(this, 0, new Intent(ACTION_USB_PERMISSION), flags);
        log("Requesting USB permission for " + vidPid(device));
        usbManager.requestPermission(device, pi);
    }

    private void openSerialPort(UsbDevice device) {
        disconnect();

        UsbSerialDriver driver = findSerialDriver(device);
        if (driver == null || driver.getPorts().isEmpty()) {
            setStatus("No driver for " + vidPid(device));
            log("All drivers exhausted for " + vidPid(device));
            return;
        }

        UsbDeviceConnection conn = usbManager.openDevice(device);
        if (conn == null) {
            setStatus("Cannot open USB device — unplug and re-plug");
            log("openDevice() returned null");
            return;
        }

        usbSerialPort = driver.getPorts().get(0);
        try {
            usbSerialPort.open(conn);
            usbSerialPort.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
            usbIoManager = new SerialInputOutputManager(usbSerialPort, this);
            usbIoManager.start();
            activeUsbDevice = device;
            connected = true;
            serialBuffer.clear();
            discardedByteCount = 0;
            stopPeriodicUsbScan();

            String drvName = driver.getClass().getSimpleName().replace("SerialDriver", "");
            log("CONNECTED: " + vidPid(device) + " [" + drvName + "] 115200 8N1");
            setStatus("LRF connected — starting measurement");

            // Schedule a "no data" warning if LRF doesn't respond
            mainHandler.postDelayed(noDataTimeoutRunnable, NO_DATA_TIMEOUT_MS);

            // STOP first (resets LRF state), then START after 150 ms
            sendRaw(PtfgProtocol.STOP_MEASUREMENT);
            mainHandler.postDelayed(this::sendStartCommand, 150);

        } catch (IOException e) {
            Log.e(TAG, "USB open failed", e);
            setStatus("USB open failed: " + e.getMessage());
            log("IOException: " + e.getMessage());
            disconnect();
        }
    }

    private void sendStartCommand() {
        if (!connected) return;
        sendRaw(PtfgProtocol.START_CONTINUOUS);
        log("TX: START_CONTINUOUS " + bytesToHex(PtfgProtocol.START_CONTINUOUS));
        setStatus("LRF connected — live ranging active");
    }

    private UsbSerialDriver findSerialDriver(UsbDevice device) {
        UsbSerialDriver d = UsbSerialProber.getDefaultProber().probeDevice(device);
        if (d != null) { log("Driver: " + d.getClass().getSimpleName()); return d; }

        int vid = device.getVendorId(), pid = device.getProductId();
        log("Default prober miss — trying all drivers for " + vidPid(device));

        @SuppressWarnings("unchecked")
        Class<? extends UsbSerialDriver>[] candidates = new Class[]{
                CdcAcmSerialDriver.class, Ch34xSerialDriver.class,
                Cp21xxSerialDriver.class, FtdiSerialDriver.class,
                ProlificSerialDriver.class
        };
        for (Class<? extends UsbSerialDriver> cls : candidates) {
            ProbeTable t = new ProbeTable();
            t.addProduct(vid, pid, cls);
            UsbSerialDriver c = new UsbSerialProber(t).probeDevice(device);
            if (c != null && !c.getPorts().isEmpty()) {
                log("Fallback driver: " + cls.getSimpleName());
                return c;
            }
        }
        return null;
    }

    private void sendRaw(byte[] cmd) {
        if (usbSerialPort == null || !connected) return;
        try {
            usbSerialPort.write(cmd, 1000);
        } catch (IOException e) {
            Log.e(TAG, "USB write failed", e);
            log("TX error: " + e.getMessage());
        }
    }

    private void disconnect() {
        mainHandler.removeCallbacks(noDataTimeoutRunnable);
        if (connected) sendRaw(PtfgProtocol.STOP_MEASUREMENT);
        connected = false;
        activeUsbDevice = null;
        serialBuffer.clear();
        discardedByteCount = 0;
        crcFailCount       = 0;
        lastRangeLogMs     = 0;
        lastNoTargetLogMs  = 0;
        lastCrcFailLogMs   = 0;
        if (usbIoManager != null) { usbIoManager.stop(); usbIoManager = null; }
        if (usbSerialPort != null) {
            try { usbSerialPort.close(); } catch (IOException ignored) {}
            usbSerialPort = null;
        }
    }

    // ─── Serial Data ─────────────────────────────────────────────────────────

    @Override
    public void onNewData(byte[] data) {
        // Cancel the "no data" timeout — we're receiving bytes
        mainHandler.removeCallbacks(noDataTimeoutRunnable);
        runOnUiThread(() -> processIncoming(data));
    }

    private void processIncoming(byte[] data) {
        // Append raw bytes to the buffer
        for (byte b : data) serialBuffer.add(b);

        // Try to extract complete packets from the buffer
        while (serialBuffer.size() >= 9) {
            int b0 = serialBuffer.get(0) & 0xFF;
            int b1 = serialBuffer.get(1) & 0xFF;

            if (b0 != 0xFB || b1 != 0x03) {
                // Not a packet start — discard this byte and keep searching
                serialBuffer.remove(0);
                discardedByteCount++;
                continue;
            }

            // Log if we had to skip bytes to re-sync
            if (discardedByteCount > 0) {
                log("Sync: discarded " + discardedByteCount + " byte(s) before FB 03");
                discardedByteCount = 0;
            }

            // Extract the 9-byte candidate packet
            byte[] packet = new byte[9];
            for (int i = 0; i < 9; i++) packet[i] = serialBuffer.get(i);

            // ALWAYS consume 9 bytes (matches web-app behaviour) — avoids re-scanning a bad packet
            for (int i = 0; i < 9; i++) serialBuffer.remove(0);

            if (!PtfgProtocol.isValidResponse(packet)) {
                // CRC failure — throttled log so continuous failures don't spam
                crcFailCount++;
                long now = System.currentTimeMillis();
                if (now - lastCrcFailLogMs >= CRC_FAIL_LOG_INTERVAL_MS) {
                    lastCrcFailLogMs = now;
                    log("CRC FAIL x" + crcFailCount + ": " + bytesToHex(packet)
                            + "\n  " + PtfgProtocol.debugDecode(packet));
                    crcFailCount = 0;
                }
                continue;
            }

            handleMeasurementPacket(packet);
        }
    }

    private void handleMeasurementPacket(byte[] packet) {
        double distance = PtfgProtocol.extractDistance(packet);

        if (distance == -2) {
            // Valid packet but LRF found no target (validFlag == 0)
            // Throttle: only log and update status every 3 s to avoid spam
            long now = System.currentTimeMillis();
            if (now - lastNoTargetLogMs >= NO_TARGET_LOG_INTERVAL_MS) {
                lastNoTargetLogMs = now;
                log("PKT OK — no target detected (aim LRF at a solid surface)");
                setStatus("LRF running — aim at target");
            }
            return;
        }

        if (distance < 0) {
            // Shouldn't reach here if CRC already passed — guard anyway
            log("PKT PARSE ERROR: " + bytesToHex(packet));
            return;
        }

        // ✓ Valid distance — update display every packet (smooth live readout)
        lastDistanceMeters = distance;
        distanceValue.setText(String.format(Locale.US, "%.1f m", distance));

        // Log and status update throttled to 1 s so the trace panel stays readable
        long now = System.currentTimeMillis();
        if (now - lastRangeLogMs >= RANGE_LOG_INTERVAL_MS) {
            lastRangeLogMs = now;
            log("RANGE: " + String.format(Locale.US, "%.1f m", distance)
                    + "  raw=[" + bytesToHex(packet) + "]");
            setStatus("LRF connected — live ranging active");
        }

        updateTargetTelemetry();
    }

    private void updateTargetTelemetry() {
        if (Double.isNaN(lastDistanceMeters)) {
            targetLocationText.setText("Target: waiting for range");
            horizontalDistanceText.setText("Horizontal: ---");
            return;
        }

        double horizDist = CoordinateCalculator.getHorizontalDistance(lastDistanceMeters, currentPitch);
        double altDelta  = lastDistanceMeters * Math.sin(Math.toRadians(currentPitch));
        horizontalDistanceText.setText(String.format(Locale.US,
                "Horiz: %.1f m  |  Slant: %.1f m  |  Δalt: %.1f m",
                horizDist, lastDistanceMeters, altDelta));

        if (userLocation == null) {
            targetLocationText.setText("Target: waiting for GPS");
            return;
        }

        double[] coords = CoordinateCalculator.calculateTargetCoordinates(
                userLocation.getLatitude(), userLocation.getLongitude(),
                horizDist, currentHeading);
        targetLocationText.setText(String.format(Locale.US,
                "Target: %.6f, %.6f", coords[0], coords[1]));
    }

    // ─── Sensors ─────────────────────────────────────────────────────────────

    @Override
    public void onSensorChanged(SensorEvent event) {
        switch (event.sensor.getType()) {

            case Sensor.TYPE_GYROSCOPE:
                gyroText.setText(String.format(Locale.US,
                        "Gyro: X=%.2f  Y=%.2f  Z=%.2f rad/s",
                        event.values[0], event.values[1], event.values[2]));
                break;

            case Sensor.TYPE_ROTATION_VECTOR: {
                float[] R = new float[9];
                SensorManager.getRotationMatrixFromVector(R, event.values);
                updateOrientation(R);
                break;
            }

            case Sensor.TYPE_ACCELEROMETER:
                System.arraycopy(event.values, 0, gravity, 0, 3);
                hasGravity = true;
                tryFusedOrientation();
                break;

            case Sensor.TYPE_MAGNETIC_FIELD:
                System.arraycopy(event.values, 0, geomagnetic, 0, 3);
                hasGeomagnetic = true;
                tryFusedOrientation();
                break;
        }
    }

    private void tryFusedOrientation() {
        if (!hasGravity || !hasGeomagnetic) return;
        float[] R = new float[9], I = new float[9];
        if (SensorManager.getRotationMatrix(R, I, gravity, geomagnetic)) updateOrientation(R);
    }

    private void updateOrientation(float[] R) {
        float[] o = new float[3];
        SensorManager.getOrientation(R, o);
        currentHeading = (float) Math.toDegrees(o[0]);
        if (currentHeading < 0) currentHeading += 360f;
        currentPitch = (float) Math.toDegrees(o[1]);
        currentRoll  = (float) Math.toDegrees(o[2]);
        sensorText.setText(String.format(Locale.US,
                "Hdg: %.1f°  |  Pitch: %.1f°  |  Roll: %.1f°",
                currentHeading, currentPitch, currentRoll));
        updateTargetTelemetry();
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    // ─── Location ────────────────────────────────────────────────────────────

    private void startLocationUpdates() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) return;

        LocationRequest req = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000).build();
        if (locationCallback == null) {
            locationCallback = new LocationCallback() {
                @Override
                public void onLocationResult(@NonNull LocationResult result) {
                    userLocation = result.getLastLocation();
                    if (userLocation == null) return;
                    userLocationText.setText(String.format(Locale.US,
                            "User: %.6f, %.6f",
                            userLocation.getLatitude(), userLocation.getLongitude()));
                    String alt = userLocation.hasAltitude()
                            ? String.format(Locale.US, "%.1f m", userLocation.getAltitude()) : "---";
                    String spd = userLocation.hasSpeed()
                            ? String.format(Locale.US, "  |  Spd: %.1f m/s", userLocation.getSpeed()) : "";
                    userAltitudeText.setText(String.format(Locale.US,
                            "Alt: %s  |  Acc: ±%.1f m%s", alt, userLocation.getAccuracy(), spd));
                    updateTargetTelemetry();
                }
            };
        }
        fusedLocationClient.requestLocationUpdates(req, locationCallback, Looper.getMainLooper());
    }

    // ─── Camera ──────────────────────────────────────────────────────────────

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> fut = ProcessCameraProvider.getInstance(this);
        fut.addListener(() -> {
            try {
                ProcessCameraProvider cp = fut.get();
                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(viewFinder.getSurfaceProvider());
                cp.unbindAll();
                cp.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview);
            } catch (ExecutionException | InterruptedException e) {
                Log.e(TAG, "Camera failed", e);
            }
        }, ContextCompat.getMainExecutor(this));
    }

    // ─── Serial IO Error ─────────────────────────────────────────────────────

    @Override
    public void onRunError(Exception e) {
        Log.e(TAG, "Serial IO error", e);
        runOnUiThread(() -> {
            log("Serial error: " + e.getMessage());
            setStatus("Serial error — reconnecting");
            resetDistanceDisplay();
            disconnect();
            startPeriodicUsbScan();
        });
    }

    // ─── Helpers ─────────────────────────────────────────────────────────────

    private void setStatus(String msg) {
        statusTextView.setText("Status: " + msg);
    }

    /**
     * Appends a timestamped line to the trace panel, keeping the last 6 lines.
     * All trace output goes through here — never call rawDataTextView.setText() directly.
     */
    private void log(String msg) {
        Log.d(TAG, msg);
        String current = rawDataTextView.getText().toString();
        String[] lines = current.split("\n", -1);
        int keep = Math.max(0, lines.length - 5);   // keep last 5 lines
        StringBuilder sb = new StringBuilder();
        for (int i = keep; i < lines.length; i++) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(lines[i]);
        }
        if (sb.length() > 0) sb.append('\n');
        sb.append(msg);
        rawDataTextView.setText(sb.toString());
    }

    private String vidPid(UsbDevice d) {
        return String.format(Locale.US, "VID:%04X PID:%04X", d.getVendorId(), d.getProductId());
    }

    private String bytesToHex(byte[] data) {
        StringBuilder sb = new StringBuilder();
        for (byte v : data) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(String.format(Locale.US, "%02X", v));
        }
        return sb.toString();
    }
}
