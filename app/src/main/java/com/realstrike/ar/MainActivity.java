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

import androidx.camera.view.LifecycleCameraController;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;

import com.google.mlkit.vision.face.*;
import com.google.mlkit.vision.common.InputImage;
import android.media.SoundPool;
import android.media.AudioAttributes;
import java.util.*;


public class MainActivity extends ComponentActivity {
    private static final int INK=0xff071517, PANEL=0xff10272b, LINE=0xff28484a,
        WHITE=0xffe9faf7, MUTED=0xff9cbabc, MINT=0xff58e8cc, AMBER=0xffffb862, RED=0xffff626d;
    private static final int CAMERA_REQUEST=41;
    private SoundPool sounds;
    private int pulse,charge,shirt,scanEpoch,flashId;
    private boolean busy,ending;
    private String feedback="";
    private long flashTime;
    private static final class Badge {
        int id,streak;
        float x,y,r;
        long frame;
        Badge(int i,float cx,float cy,float radius,long time){id=i;x=cx;y=cy;r=radius;frame=time;streak=1;}
    }
    private Map<Integer,Badge> badges=new LinkedHashMap<>();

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


    private String status="Scanning";
    private ToneGenerator tones;
    private PreviewView preview;
    private LifecycleCameraController controller;
    private FaceDetector detector;
    private ArenaHud hud;
    private Button fireButton, reloadButton;
    private final Runnable ticker=new Runnable() {
        @Override public void run() {
            if ("GAME".equals(screen)) {
                if(foreground)scanFrame();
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
        shirt=getPreferences(MODE_PRIVATE).getInt("shirt",0);
        sounds=new SoundPool.Builder().setMaxStreams(4).setAudioAttributes(
            new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
        pulse=sounds.load(this,R.raw.pulse,1);charge=sounds.load(this,R.raw.charge,1);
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
        leaveRoom(); stopCamera();
        if(tones!=null)tones.release(); if(sounds!=null)sounds.release();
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
        item(left,text("Choose a different bright, solid shirt for each player. Face the camera. Play standing still in a clear, private area with consenting friends only.",13,MUTED,false),10);
    }
    private void showHome(String message) {
        practice=false;startScreen("HOME");background(false);
        LinearLayout layout=row();layout.setGravity(Gravity.CENTER_VERTICAL);root.addView(layout,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout left=paddedContent();left.setGravity(Gravity.CENTER_VERTICAL);
        intro(left,"Shield  /  Color match");
        if(!message.isEmpty())item(left,text(message,13,AMBER,false),0);
        scrollIn(layout,left,1.05f);
        LinearLayout right=paddedContent();right.setGravity(Gravity.CENTER_VERTICAL);
        right.setBackground(rounded(0xcc10272b,LINE,0));
        item(right,text("CHOOSE A MODE",14,MINT,true),10);
        EditText name=field(playerName,"Player name",android.text.InputType.TYPE_CLASS_TEXT);
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(14)});
        item(right,name,10);
        Button choose=button("Shirt: "+Jersey.names[shirt]+"   ▾",PANEL,Jersey.colors[shirt],()->{});
        choose.setOnClickListener(v->new android.app.AlertDialog.Builder(this)
            .setTitle("Your actual shirt color").setItems(Jersey.names,(dialog,k)->{
                shirt=k;choose.setText("Shirt: "+Jersey.names[k]+"   ▾");choose.setTextColor(Jersey.colors[k]);
                getPreferences(MODE_PRIVATE).edit().putInt("shirt",shirt).apply();
            }).show());
        item(right,choose,8);
        item(right,button("Create Wi-Fi room",MINT,INK,()->{saveName(name);hostRoom();}),7);
        item(right,button("Join room",PANEL,WHITE,()->{saveName(name);showJoin();}),7);
        item(right,button("Solo practice",PANEL,WHITE,()->{saveName(name);startPractice();}),8);
        item(right,text("2–8 players  •  Shield 0.2 beta",12,MUTED,false),0);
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
        client.connect(host,pin,Jersey.encode(shirt,playerName),key);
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
            if(fresh && (s.event.equals("HIT")||s.event.equals("OUT"))){
                flashId=s.target;flashTime=SystemClock.elapsedRealtime();
                RoomConnection.Entry e=s.players.get(s.target);
                if(e!=null) feedback=Jersey.label(e.name)+"  •  "+e.hp+" HP";
            }
            if(RoomRules.LOBBY.equals(s.phase)) {showLobby();return;}
            if(RoomRules.END.equals(s.phase)||hp<=0) {
                if("GAME".equals(screen)&&fresh&&s.event.equals("OUT")){
                    ending=true;syncControls();
                    final ArenaHud old=hud;
                    ui.postDelayed(()->{if(hud==old&&"GAME".equals(screen)&&ending)showResults();},580);
                }else showResults();
                return;
            }
            if(!"GAME".equals(screen)) showGame();
            if(fresh&&s.actor==selfId) {
                if(s.event.equals("HIT")||s.event.equals("OUT")) {
                    status=s.event.equals("OUT")?"TAG OUT CONFIRMED":"TAG CONFIRMED";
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
        item(left,text("Your shirt: "+Jersey.names[shirt],20,Jersey.colors[shirt],true),7);
        item(left,text("Stand facing each other. Keep the shirt visible. Only play with different solid colors.",13,MUTED,false),12);
        if(snapshot.players.size()>1&&!Jersey.ready(snapshot))
            item(left,text("Shirt conflict or old app. Leave, change color and rejoin with Shield 0.2.",14,AMBER,true),10);
        item(left,button("Leave room",PANEL,WHITE,this::askExit),0);
        scrollIn(layout,left,1f);
        LinearLayout right=paddedContent();right.setBackground(rounded(0xe610272b,LINE,0));
        item(right,text("PLAYERS  "+snapshot.players.size()+" / "+8,16,WHITE,true),9);
        for(RoomConnection.Entry p:snapshot.players.values()) {
            item(right,playerRow(p,false),5);
        }
        RoomConnection.Entry me=snapshot.players.get(selfId);
        if(me!=null&&me.host) {
            Button start=button("Start match",MINT,INK,()->client.send("START"));
            start.setEnabled(Jersey.ready(snapshot));start.setAlpha(start.isEnabled()?1f:.45f);
            item(right,start,8);
            if(snapshot.players.size()<2)item(right,text("At least 2 players needed.",12,MUTED,false),0);
        } else item(right,text("Waiting for host to start…",13,MINT,false),0);
        scrollIn(layout,right,1.12f);
    }
    private View playerRow(RoomConnection.Entry p,boolean score) {
        LinearLayout r=row();r.setPadding(dp(10),dp(9),dp(10),dp(9));r.setBackground(rounded(INK,LINE,8));
        String name=String.format(Locale.US,"%02d  %s%s",p.id,Jersey.label(p.name),p.id==selfId?" (you)":"");
        TextView label=text(name,14,WHITE,true);
        r.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        String right=score?(p.hp>0?p.hp+" HP":"OUT")+"   "+p.points+" pts":Jersey.index(p.name)<0?"UPDATE":Jersey.names[Jersey.index(p.name)];
        r.addView(text(right,12,p.hp>0?MINT:RED,false));return r;
    }
    private void startPractice() {
        leaveRoom();practice=true;hp=100;ammo=12;dummyHp=100;lastShot=0;
        reloadUntil=0;lastDamage=0;lastFlash=0;selfId=0;
        showGame();
    }

    private void showGame() {
        startScreen("GAME");lastShot=0;ending=false;flashTime=0;status="Starting camera";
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
            if(!practice)detector=FaceDetection.getClient(new FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).setMinFaceSize(.065f).build());
            controller=new LifecycleCameraController(this);
            controller.setCameraSelector(CameraSelector.DEFAULT_BACK_CAMERA);
            controller.setEnabledUseCases(0);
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
        if(detector!=null) {detector.close();detector=null;} busy=false;scanEpoch++;
        if(preview!=null) preview.setController(null);
    }
    @Override public void onRequestPermissionsResult(int request,String[] perms,int[] results) {
        super.onRequestPermissionsResult(request,perms,results);
        if(request==CAMERA_REQUEST&&"GAME".equals(screen)) {
            if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)startCamera();
            else {status="Camera permission needed for tag scanning.";if(cameraButton!=null)cameraButton.setVisibility(View.VISIBLE);}
        }
    }
    private void clearTarget(){badges.clear();targetId=0;}
    private void scanFrame(){
        if(controller==null||busy||ending||preview==null||preview.getWidth()==0||
           preview.getPreviewStreamState().getValue()!=PreviewView.StreamState.STREAMING)return;
        cameraReady=true;
        if(cameraButton!=null)cameraButton.setVisibility(View.GONE);
        long time=SystemClock.elapsedRealtime();
        int w=preview.getWidth(),h=preview.getHeight();
        if(practice){
            Badge orb=new Badge(-1,w*(.50f+.13f*(float)Math.sin(time/1250.)),h*.46f,Math.min(w*.094f,h*.17f),time);
            orb.streak=3;badges.put(-1,orb);status="Time your tap on the orb";return;
        }
        if(detector==null)return;
        Bitmap full;
        try {full=preview.getBitmap();} catch(RuntimeException e) {clearTarget();status="Camera restarting";return;}
        if(full==null){clearTarget();return;}
        int sw=Math.min(848,w),sh=Math.max(1,Math.round((float)sw*h/w));
        Bitmap image=Bitmap.createScaledBitmap(full,sw,sh,true);
        if(image!=full)full.recycle();
        final int token=scanEpoch;
        busy=true;
        detector.process(InputImage.fromBitmap(image,0)).addOnCompleteListener(task->{
            try{
                if(token!=scanEpoch||!foreground||ending||!"GAME".equals(screen))return;
                if(!task.isSuccessful()){clearTarget();status="Scan failed • try again";return;}
                readFrame(task.getResult(),image,w,h,time);
            } finally {image.recycle();if(token==scanEpoch)busy=false;}
        });
    }
    private void readFrame(java.util.List<Face> faces,Bitmap img,int w,int h,long t){
        Map<Integer,Badge> next=new LinkedHashMap<>();
        Map<Integer,Integer> count=new HashMap<>();
        ArrayList<Integer> cols=new ArrayList<>();
        float sx=w/(float)img.getWidth(),sy=h/(float)img.getHeight();
        status=faces.isEmpty()?"Face camera • more light":"Show a solid shirt";
        for(Face f:faces){
            Rect b=f.getBoundingBox();
            int[] hist=new int[Jersey.names.length];int total=0;
            for(int iy=0;iy<10;iy++)for(int ix=0;ix<15;ix++){
                int x=Math.round(b.exactCenterX()+(ix-7)*b.width()*.115f);
                int y=Math.round(b.bottom+(.42f+iy*.095f)*b.height());
                if(x<0||y<0||x>=img.getWidth()||y>=img.getHeight())continue;
                int color=Jersey.classify(img.getPixel(x,y));
                total++;if(color>=0)hist[color]++;
            }
            int c=total>=110?Jersey.winner(hist,total):-1;
            cols.add(c);count.put(c,count.containsKey(c)?count.get(c)+1:1);
        }
        for(int i=0;i<faces.size();i++){
            int c=cols.get(i);if(c<0)continue;
            if(count.get(c)>1){status="Same color twice • no lock";continue;}
            int id=Jersey.match(snapshot,selfId,c,count.get(c));
            if(id==0){status="Unmatched: "+Jersey.names[c];continue;}
            Rect b=faces.get(i).getBoundingBox();
            Badge a=new Badge(id,b.exactCenterX()*sx,(b.bottom+b.height()*.96f)*sy,
                Math.max(dp(17),Math.min(b.width()*sx*.74f,h*.145f)),t);
            Badge old=badges.get(id);
            if(old!=null&&t-old.frame<360&&Math.hypot(a.x-old.x,a.y-old.y)<a.r*.9)
                a.streak=Math.min(9,old.streak+1);
            next.put(id,a);status=a.streak<3?"Hold steady":"Center the glowing ring";
        }
        badges=next;
    }
    private int freshTarget(){
        if(!foreground||!cameraReady||ending||preview==null||preview.getPreviewStreamState().getValue()!=PreviewView.StreamState.STREAMING)return 0;
        long now=SystemClock.elapsedRealtime();
        int overlaps=0;Badge pick=null;
        for(Badge a:badges.values()){
            if(Math.hypot(a.x-preview.getWidth()*.5,a.y-preview.getHeight()*.5)<=a.r){
                pick=a;overlaps++;
            }
        }
        if(pick==null||!Jersey.stable(pick.streak,now-pick.frame,overlaps))return 0;
        if(practice)return -1;
        RoomConnection.Entry e=snapshot==null?null:snapshot.players.get(pick.id);
        return e!=null&&Jersey.match(snapshot,selfId,Jersey.index(e.name),1)==pick.id?pick.id:0;
    }
    private void syncControls() {
        if(fireButton==null||reloadButton==null||!"GAME".equals(screen))return;
        long n=SystemClock.elapsedRealtime();
        boolean canFire=!ending&&freshTarget()!=0&&foreground&&cameraReady&&hp>0&&ammo>0&&n>=reloadUntil&&n-lastShot>=RoomRules.FIRE_INTERVAL_MS;
        fireButton.setText(freshTarget()!=0?"TAG":"SCAN");fireButton.setEnabled(canFire);fireButton.setAlpha(canFire?1f:.48f);
        reloadButton.setEnabled(hp>0&&ammo<RoomRules.MAGAZINE&&n>=reloadUntil);
        reloadButton.setAlpha(reloadButton.isEnabled()?1f:.5f);
        reloadButton.setText(n<reloadUntil?"Recharging…":"Reload");
    }
    private void fire() {
        long n=SystemClock.elapsedRealtime();
        if(!foreground||!cameraReady||hp<=0||ammo<=0||n<reloadUntil||n-lastShot<RoomRules.FIRE_INTERVAL_MS)return;
        int id=freshTarget();if(id==0||ending)return;lastShot=n;lastFlash=n;sounds.play(pulse,.85f,.85f,1,0,1);
        if(practice) {
            ammo--;
            if(id==-1){
                flashId=-1;flashTime=n;dummyHp=Math.max(0,dummyHp-RoomRules.DAMAGE);status="PRACTICE TAG CONFIRMED";
                if(dummyHp==0){showResults();return;}
            }
        }else if(client!=null)client.send("FIRE|"+Math.max(0,id));
        syncControls();if(hud!=null)hud.invalidate();
    }
    private void reload() {
        if(hp<=0||ammo>=RoomRules.MAGAZINE||SystemClock.elapsedRealtime()<reloadUntil)return;
        reloadUntil=SystemClock.elapsedRealtime()+RoomRules.RELOAD_MS;
        if(practice)ammo=RoomRules.MAGAZINE;
        else if(client!=null)client.send("RELOAD");
        status="Recharging tagger";sounds.play(charge,.85f,.85f,1,0,1);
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
        String title=practice?(cleared?"PRACTICE COMPLETE":"ELIMINATED"):(out?"ELIMINATED":RoomRules.END.equals(snapshot.phase)?"VICTORY":"MATCH PAUSED");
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
                item(right,text("Winner: "+Jersey.label(p.name),18,AMBER,true),0);break;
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

            for(Badge a:badges.values()){
                boolean glow=flashId==a.id&&n-flashTime<580;
                if(n-a.frame>350&&!glow)continue;
                RoomConnection.Entry who=practice?null:snapshot.players.get(a.id);
                if(!practice&&who==null)continue;
                int life=practice?dummyHp:who.hp;
                if(life==0&&!glow)continue;
                int hue=life>75?MINT:life>50?0xff53beff:life>25?0xffffd24a:RED;
                float x=a.x,y=a.y,r=a.r;
                if(glow){
                    float phase=(n-flashTime)/580f;
                    float rad=r*(1.65f+phase*.72f);
                    p.setShader(new RadialGradient(x,y,rad,new int[]{0x00000000,(hue&0xffffff)|0x33000000,hue},new float[]{0f,.84f,1f},Shader.TileMode.CLAMP));
                    p.setAlpha((int)(215*(1-phase)));p.setStyle(Paint.Style.FILL);
                    c.save();c.scale(1,1.48f,x,y);c.drawCircle(x,y,rad,p);c.restore();p.setShader(null);p.setAlpha(255);
                }
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(a.id==locked?3:1.5f));
                p.setColor(a.streak<3?AMBER:hue);c.drawCircle(x,y,r,p);
                for(int j=0;j<4;j++)c.drawArc(new RectF(x-r-6,y-r-6,x+r+6,y+r+6),j*90+25,40,false,p);
                float lx=Math.max(dp(78),Math.min(w-dp(78),x)),ly=Math.max(dp(44),y-3.35f*r);
                pill(c,lx-dp(74),ly-dp(34),lx+dp(74),ly+dp(3),0xea08161b);
                String label=practice?"ORB":Jersey.label(who.name);
                if(label.length()>10)label=label.substring(0,10);
                title(c,label+"   "+life+" HP",lx,ly-dp(14),WHITE,11,Paint.Align.CENTER,true);
                pill(c,lx-dp(64),ly-dp(8),lx+dp(64),ly-dp(3),LINE);
                if(life>0)pill(c,lx-dp(64),ly-dp(8),lx-dp(64)+dp(128)*life/100f,ly-dp(3),hue);
            }
            int crossColor=locked!=0?MINT:WHITE;
            p.setColor(0xa8071517);p.setStrokeWidth(dp(4));drawCross(c,cx,cy);
            p.setColor(crossColor);p.setStrokeWidth(dp(2));drawCross(c,cx,cy);
            p.setColor(crossColor);c.drawCircle(cx,cy,dp(2),p);
            String msg=locked==-1?"PRACTICE ORB":locked>0?Jersey.label(snapshot.players.get(locked).name)+"  •  LOCKED":status;
            if(!cameraReady)msg="Enable camera";
            if(n-flashTime<800&&!practice)msg=feedback;
            if(n<reloadUntil)msg="Recharging";
            if(ammo==0)msg="Tap Reload";
            float width=Math.min(w*.29f,dp(162));
            pill(c,cx-width,h-dp(54),cx+width,h-dp(20),0xe0071517);
            title(c,msg,cx,h-dp(32),locked==0?WHITE:MINT,12,Paint.Align.CENTER,true);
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
