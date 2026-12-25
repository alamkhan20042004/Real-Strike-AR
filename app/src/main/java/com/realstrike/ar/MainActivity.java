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
    private long seenEvent=-1, reloadUntil, lastShot, lastDamage, lastFlash;
    private boolean practice=false, cameraReady=false, foreground=false;
    private int hp=100, ammo=12, dummyHp=100, targetId=0;
    private long targetTime=0;
    private Rect targetRect;
    private String status="Find a game tag";
    private ToneGenerator tones;
    private PreviewView preview;
    private LifecycleCameraController controller;
    private BarcodeScanner scanner;
    private ArenaHud hud;
    private Button fireButton, reloadButton;
    private final Runnable ticker=new Runnable() {
        @Override public void run() {
            if ("GAME".equals(screen)) {
                if(hud!=null) hud.invalidate();
                syncControls();
                ui.postDelayed(this,80);
            }
        }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        immersive();
        playerName=getPreferences(MODE_PRIVATE).getString("name","Player");
        try { tones=new ToneGenerator(AudioManager.STREAM_MUSIC,48); } catch(RuntimeException ignored){}
        showHome("");
    }
    @Override protected void onResume() {super.onResume();foreground=true;immersive();}
    @Override protected void onPause() {foreground=false;clearTarget();super.onPause();}
    @Override public void onWindowFocusChanged(boolean has) {super.onWindowFocusChanged(has);if(has)immersive();}
    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN |
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY |
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }
    @Override protected void onDestroy() {
        if(tagDialog!=null)tagDialog.dismiss();
        leaveRoom(); stopCamera();
        if(tones!=null)tones.release();
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
    @Override public void onBackPressed() {
        if("HOME".equals(screen)) {super.onBackPressed();return;}
        askExit();
    }
    private void askExit() {
        if("JOIN".equals(screen)||"CONNECT".equals(screen)) {leaveRoom();showHome("");return;}
        new android.app.AlertDialog.Builder(this).setTitle("Return to main menu?")
            .setMessage(server!=null?"Leaving will close your room for everyone.":"You will leave the current session.")
            .setNegativeButton("Stay",null).setPositiveButton("Leave",(d,w)->{leaveRoom();showHome("");}).show();
    }

    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private GradientDrawable rounded(int color,int border,int radius) {
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);d.setCornerRadius(dp(radius));
        if(border!=0)d.setStroke(dp(1),border);return d;
    }
    private TextView text(String s,float size,int color,boolean bold) {
        TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);
        v.setFontFeatureSettings("tnum");
        v.setTypeface(android.graphics.Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));
        v.setIncludeFontPadding(false);return v;
    }
    private Button button(String s,int fill,int fg,Runnable action) {
        Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextColor(fg);
        b.setTextSize(14);b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        b.setPadding(dp(12),dp(6),dp(12),dp(6));b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));b.setBackgroundTintList(null);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x33ffffff),rounded(fill,fill==MINT||fill==AMBER?0:LINE,12),null));
        b.setOnClickListener(v->action.run());return b;
    }
    private EditText field(String value,String hint,int inputType) {
        EditText e=new EditText(this);e.setText(value);e.setHint(hint);e.setHintTextColor(MUTED);
        e.setTextColor(WHITE);e.setSingleLine(true);e.setInputType(inputType);e.setTextSize(16);
        e.setPadding(dp(12),dp(10),dp(12),dp(10));e.setBackground(rounded(INK,LINE,10));
        return e;
    }
    private LinearLayout col() {LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row() {LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private void item(LinearLayout l,View v,int gap) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(gap);l.addView(v,p);
    }
    private void space(LinearLayout l,int height){l.addView(new View(this),new LinearLayout.LayoutParams(-1,dp(height)));}
    private void startScreen(String key) {
        if(tagDialog!=null){tagDialog.dismiss();tagDialog=null;}
        stopCamera();ui.removeCallbacks(ticker);screen=key;
        root=new FrameLayout(this);root.setBackgroundColor(INK);
        setContentView(root);
    }
    private void background(boolean eliminated) {root.addView(new Backdrop(this,eliminated),new FrameLayout.LayoutParams(-1,-1));}
    private void scrollIn(LinearLayout parent,LinearLayout content,float weight) {
        ScrollView sv=new ScrollView(this);sv.setFillViewport(true);sv.setClipToPadding(false);
        sv.addView(content,new ScrollView.LayoutParams(-1,-2));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-1,weight);parent.addView(sv,p);
    }
    private LinearLayout paddedContent() {LinearLayout l=col();l.setPadding(dp(24),dp(18),dp(24),dp(18));return l;}
    private void intro(LinearLayout left,String sub) {
        TextView logo=text("REAL STRIKE",34,WHITE,true);logo.setLetterSpacing(.045f);
        item(left,logo,3);
        TextView label=text("A R   /   L A S E R   T A G",13,MINT,true);label.setLetterSpacing(.07f);
        item(left,label,22);item(left,text(sub,18,WHITE,true),12);
        item(left,text("Use printed player tags, not face recognition. Play stationary in a clear area and only with consenting players.",13,MUTED,false),10);
    }
    private void showHome(String message) {
        practice=false;startScreen("HOME");background(false);
        LinearLayout layout=row();layout.setGravity(Gravity.CENTER_VERTICAL);root.addView(layout,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout left=paddedContent();left.setGravity(Gravity.CENTER_VERTICAL);
        intro(left,"Your camera. Your arena.");
        if(!message.isEmpty())item(left,text(message,13,AMBER,false),0);
        scrollIn(layout,left,1.05f);
        LinearLayout right=paddedContent();right.setGravity(Gravity.CENTER_VERTICAL);
        right.setBackground(rounded(0xcc10272b,LINE,0));
        item(right,text("CHOOSE A MODE",14,MINT,true),10);
        EditText name=field(playerName,"Player name",android.text.InputType.TYPE_CLASS_TEXT);
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(18)});
        item(right,name,10);
        item(right,button("Create Wi-Fi room",MINT,INK,()->{saveName(name);hostRoom();}),7);
        item(right,button("Join room",PANEL,WHITE,()->{saveName(name);showJoin();}),7);
        item(right,button("Solo practice",PANEL,WHITE,()->{saveName(name);startPractice();}),8);
        item(right,text("2–12 players  •  QR lock test 0.1.1",12,MUTED,false),0);
        scrollIn(layout,right,1f);root.setFocusableInTouchMode(true);root.requestFocus();
    }
    private void saveName(EditText name) {
        playerName=RoomConnection.cleanName(name.getText().toString());
        getPreferences(MODE_PRIVATE).edit().putString("name",playerName).apply();
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(name.getWindowToken(),0);
    }
    private void showJoin() {
        startScreen("JOIN");background(false);
        LinearLayout layout=row();root.addView(layout,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout left=paddedContent();left.setGravity(Gravity.CENTER_VERTICAL);
        intro(left,"Join a private room");
        item(left,text("Connect all phones to the same trusted Wi-Fi. Ask the host for their IP address and six-digit code.",14,MUTED,false),0);
        scrollIn(layout,left,1);
        LinearLayout right=paddedContent();right.setGravity(Gravity.CENTER_VERTICAL);right.setBackground(rounded(PANEL,LINE,0));
        item(right,text("ROOM DETAILS",14,MINT,true),10);
        EditText ip=field("","Host IP (e.g. 192.168.1.25)",android.text.InputType.TYPE_CLASS_PHONE);
        ip.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        EditText code=field("","6-digit room code",android.text.InputType.TYPE_CLASS_NUMBER);
        code.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(6)});
        item(right,ip,10);item(right,code,10);
        TextView err=text("",13,AMBER,false);item(right,err,8);
        item(right,button("Connect",MINT,INK,()->{
            String host=ip.getText().toString().trim(), pin=code.getText().toString().trim();
            if(!validIp(host)||!pin.matches("[0-9]{6}")) {err.setText("Enter the host's IPv4 address and six-digit code.");return;}
            ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(code.getWindowToken(),0);
            roomPin=pin;address=host;
            showConnecting("Connecting to "+host);
            connect(host,pin,"",generation);
        }),7);
        item(right,button("Back",PANEL,WHITE,()->showHome("")),0);
        scrollIn(layout,right,1);
        root.setFocusableInTouchMode(true);root.requestFocus();
    }
    private static boolean validIp(String ip) {
        String[] parts=ip.split("\\.",-1);
        if(parts.length!=4)return false;
        for(String piece:parts) {
            try {if(!piece.matches("[0-9]{1,3}")||Integer.parseInt(piece)>255)return false;}
            catch(NumberFormatException e){return false;}
        }
        return true;
    }
    private void showConnecting(String s) {
        startScreen("CONNECT");background(false);
        LinearLayout panel=paddedContent();panel.setGravity(Gravity.CENTER);
        item(panel,text(s,23,WHITE,true),12);
        item(panel,new ProgressBar(this),12);
        item(panel,button("Cancel",PANEL,WHITE,()->{leaveRoom();showHome("");}),0);
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(dp(320),-2,Gravity.CENTER);root.addView(panel,p);
    }
    private void hostRoom() {
        leaveRoom();
        int token=generation;
        showConnecting("Creating private room");
        new Thread(()->{
            RoomConnection.Server next=new RoomConnection.Server();
            try {
                next.start();
                String host=RoomConnection.localAddress();
                ui.post(()->{
                    if(token!=generation||isFinishing()) { next.close();return; }
                    server=next;roomPin=next.pin;address=host;
                    connect("127.0.0.1",roomPin,next.hostKey,token);
                });
            } catch(Exception e) {
                next.close();
                ui.post(()->{if(token==generation)showHome("Could not create a room. Check Wi-Fi and try again.");});
            }
        },"room-start").start();
    }
    private void connect(String host,String pin,String key,int token) {
        if(client!=null)client.close();
        client=new RoomConnection.Client(new RoomConnection.Listener() {
            public void onMessage(String message){ui.post(()->{if(token==generation)receive(message);});}
            public void onClosed(String reason){ui.post(()->{if(token==generation){leaveRoom();showHome(reason);}});}
        });
        client.connect(host,pin,playerName,key);
    }
    private void leaveRoom() {
        generation++;seenEvent=-1;selfId=0;snapshot=null;
        RoomConnection.Client oldClient=client;client=null;
        RoomConnection.Server oldServer=server;server=null;
        if(oldClient!=null)oldClient.close();
        if(oldServer!=null)new Thread(oldServer::close,"room-close").start();
    }
    private void receive(String message) {
        try {
            if(message.startsWith("WELCOME|")) {selfId=Integer.parseInt(message.substring(8));return;}
            RoomConnection.Snapshot s=RoomConnection.Snapshot.parse(message);
            RoomConnection.Entry me=s.players.get(selfId);
            if(me==null)return;
            snapshot=s;
            boolean fresh=seenEvent!=s.eventNumber;seenEvent=s.eventNumber;
            if (fresh && s.target==selfId && (s.event.equals("HIT")||s.event.equals("OUT"))) {
                lastDamage=SystemClock.elapsedRealtime();beep(ToneGenerator.TONE_PROP_NACK);buzz();
            }
            hp=me.hp;ammo=me.ammo;
            reloadUntil=SystemClock.elapsedRealtime()+me.reloadMs;
            if(RoomRules.LOBBY.equals(s.phase)) {showLobby();return;}
            if(RoomRules.END.equals(s.phase)||hp<=0) {showResults();return;}
            if(!"GAME".equals(screen)) showGame();
            if(fresh&&s.actor==selfId) {
                if(s.event.equals("HIT")||s.event.equals("OUT")) {
                    RoomConnection.Entry hit=s.players.get(s.target);
                    if(hit!=null) {
                        status=String.format(Locale.US,"HIT  #%02d  %s  •  %d HP",hit.id,hit.name,hit.hp);
                        feedbackUntil=SystemClock.elapsedRealtime()+1300;
                    }
                    beep(ToneGenerator.TONE_PROP_ACK);
                } else if(s.event.equals("MISS"))status="NO TAG HIT";
            }
            syncControls();
        } catch(RuntimeException ex) {
            // An invalid packet never updates the display.
        }
    }
    private void showLobby() {
        startScreen("LOBBY");background(false);
        LinearLayout layout=row();root.addView(layout,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout left=paddedContent();left.setGravity(Gravity.CENTER_VERTICAL);
        item(left,text("PRIVATE ROOM",13,MINT,true),5);
        item(left,text(roomPin,38,WHITE,true),6);
        item(left,text("Host IP: "+address,15,MUTED,false),14);
        item(left,text("Your printed tag",13,MUTED,false),5);
        item(left,text(String.format(Locale.US,"PLAYER %02d",selfId),24,AMBER,true),7);
        item(left,text("Wear or hold the matching numbered QR tag. Use the same private Wi-Fi.",13,MUTED,false),12);
        item(left,button("Leave room",PANEL,WHITE,this::askExit),0);
        scrollIn(layout,left,1f);
        LinearLayout right=paddedContent();right.setBackground(rounded(0xe610272b,LINE,0));
        item(right,text("PLAYERS  "+snapshot.players.size()+" / "+RoomRules.MAX_PLAYERS,16,WHITE,true),9);
        for(RoomConnection.Entry p:snapshot.players.values()) {
            item(right,playerRow(p,false),5);
        }
        RoomConnection.Entry me=snapshot.players.get(selfId);
        if(me!=null&&me.host) {
            Button start=button("Start match",MINT,INK,()->client.send("START"));
            start.setEnabled(snapshot.players.size()>=2);start.setAlpha(start.isEnabled()?1f:.45f);
            item(right,start,8);
            if(snapshot.players.size()<2)item(right,text("At least 2 players needed.",12,MUTED,false),0);
        } else item(right,text("Waiting for host to start…",13,MINT,false),0);
        scrollIn(layout,right,1.12f);
    }
    private View playerRow(RoomConnection.Entry p,boolean score) {
        LinearLayout r=row();r.setPadding(dp(10),dp(9),dp(10),dp(9));r.setBackground(rounded(INK,LINE,8));
        String name=String.format(Locale.US,"%02d  %s%s",p.id,p.name,p.id==selfId?" (you)":"");
        TextView label=text(name,14,WHITE,true);
        r.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        String right=score?(p.hp>0?p.hp+" HP":"OUT")+"   "+p.points+" pts":p.host?"HOST":"READY";
        r.addView(text(right,12,p.hp>0?MINT:RED,false));return r;
    }
    private void startPractice() {
        leaveRoom();practice=true;hp=100;ammo=12;dummyHp=100;lastShot=0;
        reloadUntil=0;lastDamage=0;lastFlash=0;selfId=0;
        showGame();
    }

    private void showGame() {
        startScreen("GAME");lastShot=0;status=practice?"Aim at the PRACTICE tag":"Aim at another player's tag";
        preview=new PreviewView(this);preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        preview.setScaleType(PreviewView.ScaleType.FILL_CENTER);
        root.addView(preview,new FrameLayout.LayoutParams(-1,-1));
        hud=new ArenaHud(this);root.addView(hud,new FrameLayout.LayoutParams(-1,-1));

        Button exit=button("Exit",PANEL,WHITE,this::askExit);
        FrameLayout.LayoutParams e=new FrameLayout.LayoutParams(dp(78),dp(44),Gravity.TOP|Gravity.LEFT);
        e.leftMargin=dp(14);e.topMargin=dp(13);root.addView(exit,e);

        LinearLayout controls=col();controls.setGravity(Gravity.CENTER_HORIZONTAL);
        fireButton=button("TAG",AMBER,INK,this::fire);fireButton.setContentDescription("Fire virtual tag");
        controls.addView(fireButton,new LinearLayout.LayoutParams(dp(108),dp(64)));
        space(controls,10);
        reloadButton=button("Reload",PANEL,WHITE,this::reload);
        controls.addView(reloadButton,new LinearLayout.LayoutParams(dp(108),dp(46)));
        FrameLayout.LayoutParams c=new FrameLayout.LayoutParams(-2,-2,Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        c.rightMargin=dp(18);root.addView(controls,c);
        if(practice) {
            Button damage=button("Test damage",PANEL,WHITE,this::practiceDamage);
            FrameLayout.LayoutParams test=new FrameLayout.LayoutParams(dp(122),dp(44),Gravity.LEFT|Gravity.CENTER_VERTICAL);
            test.leftMargin=dp(14);root.addView(damage,test);
        }
        if(!practice) {
            Button mine=button("My QR",PANEL,MINT,this::showMyTag);
            FrameLayout.LayoutParams mp=new FrameLayout.LayoutParams(dp(96),dp(48),Gravity.CENTER_VERTICAL|Gravity.LEFT);
            mp.leftMargin=dp(14);root.addView(mine,mp);
        }
        Button cam=button("Enable camera",PANEL,WHITE,()->{
            if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)startCamera();
            else requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA_REQUEST);
        });
        // Keep recovery accessible if permission was denied or the camera could not open.
        FrameLayout.LayoutParams cp=new FrameLayout.LayoutParams(dp(138),dp(42),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        cp.bottomMargin=dp(18);root.addView(cam,cp);
        cameraButton=cam;cam.setVisibility(View.GONE);
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)startCamera();
        else {cameraButton.setVisibility(View.VISIBLE);requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA_REQUEST);}
        ui.post(ticker);
    }
    private Button cameraButton;
    private void startCamera() {
        if(!"GAME".equals(screen)||preview==null||controller!=null)return;
        try {
            scanner=BarcodeScanning.getClient(new BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build());
            controller=new LifecycleCameraController(this);
            controller.setCameraSelector(CameraSelector.DEFAULT_BACK_CAMERA);
            controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS);
            controller.setImageAnalysisBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST);
            Executor executor=ContextCompat.getMainExecutor(this);
            final BarcodeScanner scan=scanner;
            // CameraX maps barcode bounding boxes into the visible preview coordinates.
            controller.setImageAnalysisAnalyzer(executor,new MlKitAnalyzer(
                Collections.singletonList(scan),ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED,
                executor,result->{
                    if(scanner!=scan||!"GAME".equals(screen))return;
                    cameraReady=true;
                    if(cameraButton!=null)cameraButton.setVisibility(View.GONE);
                    if(!foreground){clearTarget();return;}
                    try {readTags(result.getValue(scan));}
                    catch(RuntimeException ignored){clearTarget();}
                }));
            preview.setController(controller);
            controller.bindToLifecycle(this);
            cameraReady=false;
            if(cameraButton!=null)cameraButton.setVisibility(View.GONE);
            // If no frames arrive, allow a retry rather than leaving the camera controls trapped.
            final LifecycleCameraController active=controller;
            ui.postDelayed(()->{
                if("GAME".equals(screen)&&controller==active&&!cameraReady) {
                    stopCamera();
                    status="Camera unavailable. Try enabling it again.";
                    if(cameraButton!=null)cameraButton.setVisibility(View.VISIBLE);
                }
            },6000);
        } catch(Exception e) {
            stopCamera();
            status="Camera unavailable. Check permission.";
            if(cameraButton!=null)cameraButton.setVisibility(View.VISIBLE);
        }
    }
    private void stopCamera() {
        cameraReady=false;clearTarget();
        if(controller!=null) {
            try {controller.clearImageAnalysisAnalyzer();controller.unbind();}catch(RuntimeException ignored){}
            controller=null;
        }
        if(scanner!=null) {scanner.close();scanner=null;}
        if(preview!=null) preview.setController(null);
    }
    @Override public void onRequestPermissionsResult(int request,String[] perms,int[] results) {
        super.onRequestPermissionsResult(request,perms,results);
        if(request==CAMERA_REQUEST&&"GAME".equals(screen)) {
            if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)startCamera();
            else {status="Camera permission needed for tag scanning.";if(cameraButton!=null)cameraButton.setVisibility(View.VISIBLE);}
        }
    }
    // Row masks for REALSTRIKE:01 ... REALSTRIKE:12. Bit 0 is the left module.
    private static final int[][] TAG_ROWS={
        {0x1fce7f, 0x105341, 0x17565d, 0x175e5d, 0x175d5d, 0x104a41, 0x1fd57f, 0x400, 0x91255, 0x30c2f, 0xaaed2, 0xff831, 0x94d45, 0xc2100, 0xa547f, 0x196041, 0x1c515d, 0xaac5d, 0x104b5d, 0x19ba41, 0x11c97f},
        {0x1fc67f, 0x105f41, 0x17545d, 0x175e5d, 0x175f5d, 0x104a41, 0x1fd57f, 0x200, 0x91655, 0x30f96, 0xaaef2, 0xff8a4, 0x94d62, 0xc2100, 0xa767f, 0x192641, 0x1c515d, 0xaaa5d, 0x104b5d, 0x19be41, 0x11cf7f},
        {0x1fdb7f, 0x104641, 0x17485d, 0x175b5d, 0x175b5d, 0x105741, 0x1fd57f, 0x300, 0x13f7d1, 0x15d39f, 0x1c74f8, 0x6d995, 0x6e6d, 0x1afd00, 0x1cab7f, 0x104441, 0x15735d, 0x1c745d, 0x6965d, 0x109a41, 0x18ef7f},
        {0x1fd17f, 0x105441, 0x174a5d, 0x175b5d, 0x175f5d, 0x105341, 0x1fd57f, 0x100, 0x13f3d1, 0x15d189, 0x1c754b, 0x6dd3d, 0x69ea, 0x1afb00, 0x1ccb7f, 0x100641, 0x15755d, 0x1c745d, 0x6905d, 0x109e41, 0x18ed7f},
        {0x1fcc7f, 0x104d41, 0x17565d, 0x175e5d, 0x175b5d, 0x104e41, 0x1fd57f, 0x0, 0x91255, 0x30d80, 0xaaf41, 0xffc0c, 0x94ae5, 0xc2700, 0xa167f, 0x196441, 0x1c575d, 0xaaa5d, 0x104d5d, 0x19ba41, 0x11cd7f},
        {0x1fc17f, 0x105a41, 0x174e5d, 0x175b5d, 0x175d5d, 0x105541, 0x1fd57f, 0x300, 0x13f3d1, 0x15d514, 0x1c744c, 0x6d80b, 0x6e50, 0x1afd00, 0x1cef7f, 0x100641, 0x15735d, 0x1c765d, 0x6965d, 0x109a41, 0x18ef7f},
        {0x1fda7f, 0x105a41, 0x17555d, 0x17475d, 0x175f5d, 0x105141, 0x1fd57f, 0x1b00, 0x7d47d, 0xd31be, 0x1b695a, 0x1c199, 0x188a43, 0x21900, 0x1bf47f, 0x175d41, 0xd975d, 0x4915d, 0x18d5d, 0x178641, 0x97f},
        {0x1fd67f, 0x105c41, 0x175f5d, 0x17475d, 0x175d5d, 0x105541, 0x1fd57f, 0x1f00, 0x7d27d, 0xd3223, 0x1b6ace, 0x1c738, 0x1888d1, 0x23b00, 0x1b907f, 0x171b41, 0xd975d, 0x4975d, 0x18d5d, 0x178641, 0x97f},
        {0x1fc87f, 0x104741, 0x175e5d, 0x175e5d, 0x175b5d, 0x104a41, 0x1fd57f, 0x200, 0x91055, 0x30da4, 0xaacf5, 0xffa38, 0x94850, 0xc0500, 0xa507f, 0x196441, 0x1c575d, 0xaaa5d, 0x104d5d, 0x19be41, 0x11cb7f},
        {0x1fd77f, 0x105141, 0x175d5d, 0x174e5d, 0x17555d, 0x105841, 0x1fd57f, 0x1800, 0x1d35f9, 0x1cf196, 0x923d4, 0x24da3, 0x3a24f, 0x1af900, 0x12b77f, 0x6db41, 0x1fdf5d, 0x71f5d, 0x1ae65d, 0xf6241, 0x92b7f},
        {0x1fc17f, 0x105241, 0x17425d, 0x17555d, 0x175f5d, 0x105341, 0x1fd57f, 0x300, 0x13f7d1, 0x15d220, 0x1c77e6, 0x6da09, 0x2bea, 0x1aff00, 0x1c897f, 0x104641, 0x15735d, 0x1c765d, 0x6905d, 0x109c41, 0x18e97f},
        {0x1fcc7f, 0x104541, 0x175a5d, 0x17505d, 0x17595d, 0x104841, 0x1fd57f, 0x0, 0x91655, 0x30ab4, 0xaaceb, 0xffe0e, 0x90f5f, 0xc2500, 0xa707f, 0x192441, 0x1c575d, 0xaaa5d, 0x104b5d, 0x19bc41, 0x11cb7f}
    };
    private android.app.AlertDialog tagDialog;
    private long feedbackUntil;
    private String scanHint="Center the other player's QR";
    private void showMyTag() {
        if(practice || selfId<1 || selfId>TAG_ROWS.length || tagDialog!=null)return;
        clearTarget();
        final int[] rows=TAG_ROWS[selfId-1];
        LinearLayout panel=row();
        panel.setBackgroundColor(INK);
        View qr=new View(this) {
            final Paint paint=new Paint();
            @Override protected void onDraw(Canvas c) {
                c.drawColor(Color.WHITE);
                int cell=Math.min(getWidth(),getHeight())/29;
                int x0=(getWidth()-21*cell)/2,y0=(getHeight()-21*cell)/2;
                paint.setColor(Color.BLACK);
                for(int y=0;y<21;y++)for(int x=0;x<21;x++)
                    if((rows[y] & (1<<x))!=0)
                        c.drawRect(x0+x*cell,y0+y*cell,x0+(x+1)*cell,y0+(y+1)*cell,paint);
            }
        };
        int size=Math.min((int)(root.getHeight()*.78f),(int)(root.getWidth()*.49f));
        panel.addView(qr,new LinearLayout.LayoutParams(size,size));
        LinearLayout info=paddedContent();
        item(info,text(String.format(Locale.US,"PLAYER %02d",selfId),19,MINT,true),8);
        item(info,text(playerName,15,WHITE,true),10);
        final TextView health=text("HP "+hp,23,AMBER,true);
        item(info,health,12);
        item(info,button("Back to aim",MINT,INK,()->{if(tagDialog!=null)tagDialog.dismiss();}),0);
        panel.addView(info,new LinearLayout.LayoutParams(-2,-2));
        final android.app.AlertDialog dlg=new android.app.AlertDialog.Builder(this).setView(panel).create();
        tagDialog=dlg;
        dlg.setOnDismissListener(d->{if(tagDialog==dlg)tagDialog=null; clearTarget();});
        dlg.show();
        dlg.getWindow().setLayout(Math.min((int)(root.getWidth()*.95f),size+dp(220)),-2);
        health.post(new Runnable(){
            public void run(){
                if(tagDialog!=dlg||!dlg.isShowing())return;
                health.setText("HP "+hp);
                health.postDelayed(this,100);
            }
        });
    }
    static int parseGameTag(String raw) {
        if(raw==null||!raw.matches("REALSTRIKE:(0[1-9]|1[0-2])"))return 0;
        return Integer.parseInt(raw.substring(PREFIX.length()));
    }
    static boolean validOpponent(int id,int self,RoomConnection.Snapshot room) {
        if(room==null||!RoomRules.PLAY.equals(room.phase)||id==self||self<=0)return false;
        RoomConnection.Entry e=room.players.get(id),me=room.players.get(self);
        return e!=null&&e.hp>0&&me!=null&&me.hp>0;
    }
    private void readTags(java.util.List<Barcode> tags) {
        clearTarget();
        scanHint=practice?"Center PRACTICE QR":"Center opponent QR • Other phone: My QR";
        if(tags==null||preview==null||tagDialog!=null)return;
        int cx=preview.getWidth()/2,cy=preview.getHeight()/2;
        int candidate=0;
        Rect found=null;
        for(Barcode b:tags) {
            Rect box=b.getBoundingBox();
            if(box==null)continue;
            if(!box.contains(cx,cy)){scanHint="Move the QR to the center";continue;}
            String raw=b.getRawValue();
            int id=practice?((PREFIX+"PRACTICE").equals(raw)?-1:0):parseGameTag(raw);
            if(candidate!=0){scanHint="Overlapping tags • show one QR";return;}
            if(id==0){scanHint=practice?"Use PRACTICE QR":"Use a numbered player QR";return;}
            if(id==selfId){scanHint="Your own QR • choose opponent";return;}
            if(!practice&&!validOpponent(id,selfId,snapshot)){scanHint="Player inactive or absent";return;}
            candidate=id;found=new Rect(box);
        }
        if(candidate!=0){targetId=candidate;targetRect=found;targetTime=SystemClock.elapsedRealtime();}
    }
    private void clearTarget() {targetId=0;targetRect=null;targetTime=0;}
    private int freshTarget() {
        if(!foreground||!cameraReady||tagDialog!=null||SystemClock.elapsedRealtime()-targetTime>=300)return 0;
        if(practice)return targetId==-1?-1:0;
        return validOpponent(targetId,selfId,snapshot)?targetId:0;
    }
    private void syncControls() {
        if(fireButton==null||reloadButton==null||!"GAME".equals(screen))return;
        long n=SystemClock.elapsedRealtime();
        boolean canFire=(practice||freshTarget()>0)&&foreground&&cameraReady&&hp>0&&ammo>0&&n>=reloadUntil&&n-lastShot>=RoomRules.FIRE_INTERVAL_MS;
        fireButton.setEnabled(canFire);fireButton.setAlpha(canFire?1f:.48f);
        reloadButton.setEnabled(hp>0&&ammo<RoomRules.MAGAZINE&&n>=reloadUntil);
        reloadButton.setAlpha(reloadButton.isEnabled()?1f:.5f);
        reloadButton.setText(n<reloadUntil?"Recharging…":"Reload");
    }
    private void fire() {
        long n=SystemClock.elapsedRealtime();
        if(!foreground||!cameraReady||hp<=0||ammo<=0||n<reloadUntil||n-lastShot<RoomRules.FIRE_INTERVAL_MS)return;
        int id=freshTarget();
        if(!practice && id<=0)return;
        lastShot=n;lastFlash=n;beep(ToneGenerator.TONE_PROP_BEEP);
        if(practice) {
            ammo--;
            if(id==-1){
                dummyHp=Math.max(0,dummyHp-RoomRules.DAMAGE);status="PRACTICE TAG CONFIRMED";
                if(dummyHp==0){showResults();return;}
            }else status="Center the practice QR tag";
        }else if(client!=null)client.send("FIRE|"+id);
        syncControls();if(hud!=null)hud.invalidate();
    }
    private void reload() {
        if(hp<=0||ammo>=RoomRules.MAGAZINE||SystemClock.elapsedRealtime()<reloadUntil)return;
        reloadUntil=SystemClock.elapsedRealtime()+RoomRules.RELOAD_MS;
        if(practice)ammo=RoomRules.MAGAZINE;
        else if(client!=null)client.send("RELOAD");
        status="Recharging tagger";beep(ToneGenerator.TONE_PROP_BEEP2);
        syncControls();
    }
    private void practiceDamage() {
        if(!practice)return;
        hp=Math.max(0,hp-RoomRules.DAMAGE);lastDamage=SystemClock.elapsedRealtime();buzz();beep(ToneGenerator.TONE_PROP_NACK);
        if(hp==0)showResults();
    }
    private void beep(int tone) {if(tones!=null)try{tones.startTone(tone,90);}catch(RuntimeException ignored){}}
    private void buzz() {
        Vibrator v=(Vibrator)getSystemService(VIBRATOR_SERVICE);
        if(v!=null&&v.hasVibrator()){
            if(Build.VERSION.SDK_INT>=26)v.vibrate(VibrationEffect.createOneShot(110,VibrationEffect.DEFAULT_AMPLITUDE));
            else v.vibrate(110);
        }
    }
    private void showResults() {
        boolean cleared=practice&&dummyHp==0;
        boolean out=hp<=0;
        startScreen("RESULT");background(out);
        LinearLayout layout=row();root.addView(layout,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout left=paddedContent();left.setGravity(Gravity.CENTER_VERTICAL);
        String title=practice?(cleared?"PRACTICE COMPLETE":"ELIMINATED"):(out?"ELIMINATED":RoomRules.END.equals(snapshot.phase)?"MATCH COMPLETE":"MATCH PAUSED");
        item(left,text(title,30,out?RED:MINT,true),10);
        item(left,text(out?"Camera off. Stop moving and lower your phone.":practice?"All four virtual hits confirmed.":"Camera off. Round finished.",16,WHITE,false),20);
        if(practice) {
            item(left,button("Retry practice",MINT,INK,this::startPractice),8);
        } else {
            RoomConnection.Entry me=snapshot.players.get(selfId);
            if(me!=null&&me.host&&RoomRules.END.equals(snapshot.phase))
                item(left,button("New round",MINT,INK,()->client.send("RESET")),8);
            else if(!RoomRules.END.equals(snapshot.phase))item(left,text("Waiting for round to finish…",13,MUTED,false),10);
            else item(left,text("Waiting for host to start a new round.",13,MUTED,false),10);
        }
        item(left,button("Return to menu",PANEL,WHITE,this::askExit),0);
        scrollIn(layout,left,1);
        LinearLayout right=paddedContent();right.setBackground(rounded(PANEL,LINE,0));
        item(right,text(practice?"PRACTICE STATS":"SCOREBOARD",15,MINT,true),12);
        if(practice) {
            item(right,text("Target health   "+dummyHp+"/100",19,WHITE,true),13);
            item(right,text("Your health       "+hp+"/100",19,WHITE,true),10);
            item(right,text("Charge remaining   "+ammo,15,MUTED,false),0);
        } else {
            ArrayList<RoomConnection.Entry> entries=new ArrayList<>(snapshot.players.values());
            Collections.sort(entries,(a,b)->{int byAlive=Integer.compare(b.hp>0?1:0,a.hp>0?1:0);return byAlive!=0?byAlive:Integer.compare(b.points,a.points);});
            for(RoomConnection.Entry p:entries)item(right,playerRow(p,true),6);
            if(RoomRules.END.equals(snapshot.phase))for(RoomConnection.Entry p:entries)if(p.hp>0) {
                item(right,text("Winner: "+p.name,18,AMBER,true),0);break;
            }
        }
        scrollIn(layout,right,1.12f);
    }

    private final class Backdrop extends View {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);final boolean red;
        Backdrop(Context c,boolean red){super(c);this.red=red;setLayerType(View.LAYER_TYPE_SOFTWARE,null);}
        @Override protected void onDraw(Canvas c){
            float w=getWidth(),h=getHeight();
            paint.setShader(new LinearGradient(0,0,w,h,red?0xff431d27:0xff143c40,INK,Shader.TileMode.CLAMP));
            c.drawRect(0,0,w,h,paint);paint.setShader(null);
            paint.setColor(red?0x44ff626d:0x3358e8cc);paint.setStrokeWidth(dp(1));
            for(float x=0;x<w;x+=dp(42))c.drawLine(x,0,x,h,paint);
            for(float y=0;y<h;y+=dp(42))c.drawLine(0,y,w,y,paint);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1.5f));
            if(red)paint.setMaskFilter(new BlurMaskFilter(dp(10),BlurMaskFilter.Blur.NORMAL));
            for(int i=1;i<=3;i++)c.drawCircle(w*.25f,h*.55f,dp(48)*i,paint);
            paint.setMaskFilter(null);paint.setStyle(Paint.Style.FILL);
        }
    }
    private final class ArenaHud extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        ArenaHud(Context c){super(c);setClickable(false);}
        void title(Canvas c,String s,float x,float y,int color,float size,Paint.Align a,boolean bold) {
            p.setStyle(Paint.Style.FILL);p.setShader(null);p.setColor(color);p.setTextAlign(a);
            p.setTextSize(dp(size));p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));
            p.setShadowLayer(dp(2),0,dp(1),0xff000000);c.drawText(s,x,y,p);p.clearShadowLayer();
        }
        void pill(Canvas c,float l,float t,float r,float b,int fill) {
            p.setStyle(Paint.Style.FILL);p.setShader(null);p.setColor(fill);
            c.drawRoundRect(l,t,r,b,dp(8),dp(8),p);
        }
        @Override protected void onDraw(Canvas c) {
            float w=getWidth(),h=getHeight(),cx=w/2f,cy=h/2f;
            long n=SystemClock.elapsedRealtime();int locked=freshTarget();
            // Restrained edge effect, never blur the live view while players can move.
            float critical=(100-hp)/100f;
            float hit=Math.max(0,1-(n-lastDamage)/500f);
            float strength=Math.min(.68f,critical*.46f+hit*.50f);
            if(strength>.01f) {
                int edge=((int)(strength*255)<<24)|0x00d62336;
                p.setShader(new RadialGradient(cx,cy,Math.max(w,h)*.60f,new int[]{0x00000000,0x00000000,edge},new float[]{0f,.43f,1f},Shader.TileMode.CLAMP));
                c.drawRect(0,0,w,h,p);p.setShader(null);
            }
            if(n-lastFlash<105) {p.setColor(0x38ffb862);c.drawRect(0,0,w,h,p);}
            pill(c,cx-dp(90),dp(12),cx+dp(90),dp(49),0xdd071517);
            title(c,practice?"PRACTICE":"LIVE / FREE FOR ALL",cx,dp(34),MINT,12,Paint.Align.CENTER,true);
            String count=practice?"TARGET "+dummyHp+"%":(snapshot==null?"":snapshot.alive()+" / "+snapshot.players.size()+" ACTIVE");
            title(c,count,w-dp(16),dp(32),WHITE,12,Paint.Align.RIGHT,true);

            if(locked!=0&&targetRect!=null) {
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(2));p.setColor(MINT);
                c.drawRoundRect(new RectF(targetRect),dp(4),dp(4),p);
                p.setStyle(Paint.Style.FILL);
            }
            int crossColor=locked!=0?MINT:WHITE;
            p.setColor(0xa8071517);p.setStrokeWidth(dp(4));drawCross(c,cx,cy);
            p.setColor(crossColor);p.setStrokeWidth(dp(2));drawCross(c,cx,cy);
            p.setColor(crossColor);c.drawCircle(cx,cy,dp(2),p);
            String target=locked==-1?"PRACTICE LOCK":locked>0?String.format(Locale.US,"TAG %02d LOCKED",locked):"CENTER A QR TAG";
            if(!cameraReady)target="CAMERA NOT READY";
            pill(c,cx-dp(88),cy+dp(29),cx+dp(88),cy+dp(56),0xd9071517);
            title(c,target,cx,cy+dp(47),locked!=0?MINT:WHITE,11,Paint.Align.CENTER,true);
            String detail=status;
            if(cameraReady && n>=feedbackUntil && n>=reloadUntil){
                RoomConnection.Entry opponent=locked>0&&snapshot!=null?snapshot.players.get(locked):null;
                detail=opponent==null?(locked==-1?"Practice target":scanHint):opponent.name+"  •  "+opponent.hp+" HP";
            }
            title(c,detail,cx,cy+dp(73),AMBER,11,Paint.Align.CENTER,false);

            float left=dp(16),bottom=h-dp(18),barWidth=Math.min(dp(180),w*.29f);
            pill(c,left-dp(5),bottom-dp(50),left+barWidth+dp(5),bottom+dp(5),0xdd071517);
            title(c,"VITALS  "+hp+" / 100",left,bottom-dp(26),WHITE,13,Paint.Align.LEFT,true);
            pill(c,left,bottom-dp(16),left+barWidth,bottom-dp(5),LINE);
            if(hp>0)pill(c,left,bottom-dp(16),left+barWidth*(hp/100f),bottom-dp(5),hp>50?MINT:hp>25?AMBER:RED);
            float right=w-dp(16);
            pill(c,right-dp(134),bottom-dp(50),right+dp(4),bottom+dp(5),0xdd071517);
            title(c,String.format(Locale.US,"%02d / %02d",ammo,RoomRules.MAGAZINE),right,bottom-dp(23),AMBER,21,Paint.Align.RIGHT,true);
            title(c,n<reloadUntil?"RECHARGING":"TAG CHARGE",right,bottom-dp(7),MUTED,10,Paint.Align.RIGHT,true);
        }
        void drawCross(Canvas c,float x,float y) {
            p.setStyle(Paint.Style.STROKE);
            float a=dp(9),b=dp(23);
            c.drawLine(x-b,y,x-a,y,p);c.drawLine(x+a,y,x+b,y,p);
            c.drawLine(x,y-b,x,y-a,p);c.drawLine(x,y+a,x,y+b,p);
            p.setStyle(Paint.Style.FILL);
        }
    }
}
