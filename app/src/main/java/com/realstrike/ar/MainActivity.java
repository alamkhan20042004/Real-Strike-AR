package com.realstrike.ar;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;

import androidx.activity.ComponentActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.mlkit.vision.MlKitAnalyzer;
import androidx.camera.view.CameraController;
import androidx.camera.view.LifecycleCameraController;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;

import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScannerOptions;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.common.Barcode;

import java.util.*;
import java.util.concurrent.Executor;

public class MainActivity extends ComponentActivity {
    private static final int INK=0xff071517, PANEL=0xff10272b, LINE=0xff28484a,
        WHITE=0xffe9faf7, MUTED=0xff9cbabc, MINT=0xff58e8cc, AMBER=0xffffb862, RED=0xffff626d;
    private static final int CAMERA_REQUEST=41;
    private static final String PREFIX="REALSTRIKE:";
    private final Handler ui=new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private String screen="HOME", playerName="Player", roomPin="", address="", notice="";
    private RoomConnection.Server server;
    private RoomConnection.Client client;
    private RoomConnection.Snapshot snapshot;
    private int selfId=0, generation=0;
