package br.com.sef100.diagnostic;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.content.res.ColorStateList;
import android.hardware.usb.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import com.hoho.android.usbserial.driver.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/** Interface local. Nenhum comando é enviado automaticamente ao conectar. */
public final class MainActivity extends Activity {
    private static final String PERMISSION = "br.com.sef100.diagnostic.USB_PERMISSION";
    private final ScheduledExecutorService io = Executors.newSingleThreadScheduledExecutor();
    private final AtomicBoolean stop = new AtomicBoolean(false);
    private final LineFramer framer = new LineFramer();
    private final byte[] rx = new byte[4096];
    private final ArrayDeque<String> received = new ArrayDeque<>();
    private UsbManager usb;
    private UsbSerialPort port; // acessado somente pela thread de I/O
    private UsbDeviceConnection connection;
    private int deviceId = -1; // thread de I/O
    private boolean connected, busy, requesting, destroyed;
    private int pendingId = -1, pendingBaud, selectedId = -1;
    private volatile boolean detached;
    private boolean profileApproved;
    private boolean dark, foreground, polling;
    private int pageIndex, pollIndex;
    private final Handler monitor = new Handler(Looper.getMainLooper());
    private LinearLayout shell, pages, nav;
    private final LinearLayout[] page = new LinearLayout[4];
    private final Button[] tabs = new Button[4], models = new Button[4];
    private final String[] modelNames = {"P12","P7","P6","P2"};
    private String chosenModel="P7", readOut=null, readIn=null;
    private TextView link, ack, modelRead, outRead, inputSummary, volt, amp, watt;
    private final TextView[] leds = new TextView[16];
    private CheckBox auto;
    private CurrentChart chart;
    private int bg, surface, elevated, ink, muted, accent, green, edge;
    private final Runnable pollTick=new Runnable(){
        @Override public void run(){
            if(destroyed)return;
            if(foreground&&connected&&!busy&&profileApproved&&auto!=null&&auto.isChecked()&&pageIndex==0){
                String[] q={"ACK?","IN?","CURRENT?"};
                polling=true;
                send(q[pollIndex++%q.length]);
                if(!busy)polling=false;
            }
            monitor.postDelayed(this,450);
        }
    };
    private LinearLayout root, actions, panel;
    private TextView status, log, outputLabel;
    private ScrollView logScroll;
    private EditText baud, terminal, script, timeout, repetitions, expectedOk, delay;
    private Spinner ending, model;
    private Button connect, disconnect, halt, profile;
    private final List<View> controls = new ArrayList<>();
    private final ToggleButton[] bits = new ToggleButton[24];
    private final BroadcastReceiver usbEvents = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
            if (PERMISSION.equals(intent.getAction())) {
                if (!requesting) return;
                if (device != null && device.getDeviceId()!=pendingId) return;
                // A permissão real é conferida no UsbManager, não apenas no broadcast.
                UsbDevice chosen = null;
                for (UsbDevice d : usb.getDeviceList().values()) if (d.getDeviceId()==pendingId) chosen=d;
                requesting=false; updateButtons();
                if (chosen!=null && usb.hasPermission(chosen)) open(chosen,pendingBaud);
                else status.setText("Permissão USB não concedida");
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(intent.getAction()) && device!=null) {
                if (device.getDeviceId()==selectedId || (requesting && device.getDeviceId()==pendingId)) {
                    detached=true; stop.set(true); requesting=false;
                    status.setText("USB removido — estado físico desconhecido");
                    connected=false; updateButtons();
                    io.execute(() -> { closePort(); ui(() -> { busy=false; selectedId=-1; updateButtons(); }); });
                }
            }
        }
    };
    @Override public void onCreate(Bundle state) {
        dark=getPreferences(0).getBoolean("dark",true);
        setTheme(dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        usb=(UsbManager)getSystemService(USB_SERVICE);
        buildUi();
        IntentFilter own = new IntentFilter(PERMISSION);
        IntentFilter detach = new IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT>=33) {
            registerReceiver(usbEvents,own,Context.RECEIVER_NOT_EXPORTED);
            registerReceiver(usbEvents,detach,Context.RECEIVER_EXPORTED);
        } else { registerReceiver(usbEvents,own); registerReceiver(usbEvents,detach); }
        io.scheduleWithFixedDelay(() -> {
            if (port!=null && !detached) {
                try { read(80); received.clear(); }
                catch (Exception e) { failConnection(e); }
            }
        },100,20,TimeUnit.MILLISECONDS);
        updateButtons();
        monitor.postDelayed(pollTick,450);
    }
    private int dp(int v) { return (int)(v*getResources().getDisplayMetrics().density+0.5f); }
    private void ui(Runnable r) { runOnUiThread(() -> {if (!destroyed) r.run();}); }
    private GradientDrawable shape(int color,int radius,int stroke){
        GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius));
        if(stroke!=0)d.setStroke(dp(1),stroke); return d;
    }
    private void paint(View v,int color,int radius,int stroke){v.setBackground(shape(color,radius,stroke));}
    private TextView text(String s,int size) {
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(ink);t.setPadding(0,dp(3),0,dp(3));return t;
    }
    private TextView caption(LinearLayout parent,String s){TextView t=text(s,12);t.setTextColor(muted);parent.addView(t);return t;}
    private TextView heading(LinearLayout parent,String s,int size){
        TextView t=text(s,size);t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);parent.addView(t);return t;
    }
    private void title(String s){heading(root,s,19);}
    private LinearLayout row(LinearLayout parent){LinearLayout r=new LinearLayout(this);r.setOrientation(LinearLayout.HORIZONTAL);parent.addView(r,new LinearLayout.LayoutParams(-1,-2));return r;}
    private LinearLayout card(LinearLayout parent){
        LinearLayout c=new LinearLayout(this);c.setOrientation(LinearLayout.VERTICAL);c.setPadding(dp(14),dp(12),dp(14),dp(12));paint(c,surface,18,edge);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(10);parent.addView(c,lp);return c;
    }
    private void styleButton(Button b,boolean selected,boolean primary){
        int c=selected?accent:(primary?elevated:surface);
        paint(b,c,12,selected?0:edge);b.setTextColor(selected?Color.WHITE:ink);
        b.setTextSize(12);b.setMinHeight(dp(44));b.setMinimumHeight(dp(44));b.setMinWidth(0);b.setMinimumWidth(0);
        b.setPadding(dp(5),dp(6),dp(5),dp(6));
        b.setStateListAnimator(null);
    }
    private Button button(LinearLayout parent,String caption,Runnable task,boolean controlled){
        Button b=new Button(this);b.setText(caption);b.setAllCaps(false);styleButton(b,false,true);b.setOnClickListener(v->task.run());
        LinearLayout.LayoutParams lp=parent.getOrientation()==LinearLayout.HORIZONTAL?new LinearLayout.LayoutParams(0,-2,1):new LinearLayout.LayoutParams(-1,-2);
        lp.setMargins(dp(3),dp(4),dp(3),dp(4));parent.addView(b,lp);if(controlled)controls.add(b);return b;
    }
    private EditText edit(LinearLayout parent,String value,String hint,boolean numeric,boolean multi){
        EditText e=new EditText(this);e.setHint(hint);e.setText(value);e.setTextSize(14);e.setTextColor(ink);e.setHintTextColor(muted);
        e.setInputType(numeric?InputType.TYPE_CLASS_NUMBER:(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS|(multi?InputType.TYPE_TEXT_FLAG_MULTI_LINE:0)));
        e.setSingleLine(!multi);if(multi){e.setMinLines(5);e.setGravity(Gravity.TOP);e.setTypeface(Typeface.MONOSPACE);}
        paint(e,bg,10,edge);e.setPadding(dp(12),dp(10),dp(12),dp(10));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(4),0,dp(6));parent.addView(e,lp);return e;
    }
    private Spinner spinner(LinearLayout parent,String... values){
        Spinner s=new Spinner(this);ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,values);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);parent.addView(s);return s;
    }
    private LinearLayout newPage(int n){
        ScrollView sc=new ScrollView(this);sc.setFillViewport(true);sc.setClipToPadding(false);
        LinearLayout p=new LinearLayout(this);p.setOrientation(LinearLayout.VERTICAL);p.setPadding(dp(14),dp(10),dp(14),dp(18));
        sc.addView(p,new ScrollView.LayoutParams(-1,-2));pages.addView(sc,new LinearLayout.LayoutParams(-1,-1));page[n]=p;return p;
    }
    private void showPage(int n){
        pageIndex=n;for(int i=0;i<4;i++){pages.getChildAt(i).setVisibility(i==n?View.VISIBLE:View.GONE);styleButton(tabs[i],i==n,false);}
    }
    private TextView metric(LinearLayout r,String name,String unit){
        LinearLayout c=new LinearLayout(this);c.setOrientation(LinearLayout.VERTICAL);paint(c,elevated,12,edge);c.setPadding(dp(9),dp(9),dp(9),dp(9));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(3),dp(3),dp(3),dp(3));r.addView(c,lp);
        caption(c,name);TextView v=heading(c,"—",20);v.setTextColor(accent);v.setMaxLines(1);if(Build.VERSION.SDK_INT>=26)v.setAutoSizeTextTypeUniformWithConfiguration(12,20,1,android.util.TypedValue.COMPLEX_UNIT_SP);else v.setTextSize(16);
        caption(c,unit);return v;
    }
    private void buildUi(){
        bg=Color.parseColor(dark?"#0B1220":"#F2F6FA");surface=Color.parseColor(dark?"#151F30":"#FFFFFF");
        elevated=Color.parseColor(dark?"#202D40":"#E9EFF6");ink=Color.parseColor(dark?"#F3F6FC":"#15243A");muted=Color.parseColor(dark?"#A7B7CA":"#52647A");
        accent=Color.parseColor(dark?"#2385C5":"#1768AC");green=Color.parseColor(dark?"#25B978":"#167D50");edge=Color.parseColor(dark?"#304057":"#D5DFEA");
        shell=new LinearLayout(this);shell.setOrientation(LinearLayout.VERTICAL);shell.setBackgroundColor(bg);
        shell.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;});
        getWindow().setStatusBarColor(bg);getWindow().setNavigationBarColor(bg);if(!dark)getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        setContentView(shell);
        LinearLayout head=new LinearLayout(this);head.setOrientation(LinearLayout.VERTICAL);head.setPadding(dp(16),dp(12),dp(16),dp(4));shell.addView(head);
        LinearLayout h=row(head);LinearLayout brand=new LinearLayout(this);brand.setOrientation(LinearLayout.VERTICAL);h.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
        TextView logo=heading(brand,"SEF100  /  Diagnostic",23);logo.setTextColor(ink);caption(brand,"16IN24OUT  ·  SANDRETTO  ·  TEXTO");
        link=text("USB OFF",11);link.setTextColor(muted);link.setGravity(Gravity.CENTER);link.setPadding(dp(10),dp(8),dp(10),dp(8));paint(link,elevated,12,edge);h.addView(link);
        status=caption(head,"Desconectado");status.setMaxLines(3);
        LinearLayout quick=row(head);
        connect=button(quick,"Conectar USB",()->{if(baud.getText().toString().isEmpty()){showPage(3);toast("Informe o baud rate real");}else chooseDevice();},false);
        disconnect=button(quick,"Desconectar",this::disconnect,false);
        halt=button(quick,"Parar",()->{stop.set(true);if(auto!=null)auto.setChecked(false);status.setText("Interrompendo — verifique estado físico");},false);halt.setTextColor(Color.rgb(225,104,104));
        nav=row(shell);nav.setPadding(dp(10),0,dp(10),dp(4));String[] names={"Manual","Automático","Serial","Ajustes"};
        for(int i=0;i<4;i++){final int k=i;tabs[i]=button(nav,names[i],()->showPage(k),false);}
        pages=new LinearLayout(this);pages.setOrientation(LinearLayout.VERTICAL);shell.addView(pages,new LinearLayout.LayoutParams(-1,0,1));
        root=newPage(0);
        LinearLayout c=card(root);heading(c,"Placa e comunicação",17);LinearLayout r=row(c);
        ack=text("ACK  —",16);ack.setTextColor(muted);r.addView(ack,new LinearLayout.LayoutParams(0,-2,1));
        modelRead=text("Modelo  —",14);modelRead.setGravity(Gravity.END);r.addView(modelRead,new LinearLayout.LayoutParams(0,-2,1));
        caption(c,"Modelo a selecionar");r=row(c);
        for(int i=0;i<4;i++){final int k=i;models[i]=button(r,modelNames[i],()->{chosenModel=modelNames[k];paintModels();},false);}
        paintModels();
        profile=button(c,"Conferir e habilitar perfil da API",()->new AlertDialog.Builder(this).setTitle("Perfil TEXTO")
            .setMessage("Confira HELP: MODEL, OUT, IN?, ACK?, RESET e CURRENT?. Os números dos botões são posições da string; valide a ordem e polaridade na bancada. Nenhum valor será simulado.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Conferi",(d,v)->{profileApproved=true;updateButtons();}).show(),true);
        panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);c.addView(panel);
        r=row(panel);button(r,"Consultar",()->send("MODEL?"),true);button(r,"Aplicar modelo",()->confirmSend("MODEL:"+chosenModel),true);
        c=card(root);heading(c,"Instrumentação",17);r=row(c);volt=metric(r,"Tensão","V");amp=metric(r,"Corrente","mA");watt=metric(r,"Potência","W");
        chart=new CurrentChart();c.addView(chart,new LinearLayout.LayoutParams(-1,dp(94)));caption(c,"Histórico de corrente · somente amostras recebidas");
        auto=new CheckBox(this);auto.setText("Monitorar ACK, entradas e consumo");auto.setTextColor(ink);auto.setButtonTintList(ColorStateList.valueOf(accent));c.addView(auto);
        r=row(c);button(r,"ACK?",()->send("ACK?"),true);button(r,"Consumo",()->send("CURRENT?"),true);
        c=card(root);heading(c,"Saídas digitais",17);
        outputLabel=caption(c,"0/24 selecionadas · proposta local");outRead=caption(c,"Último OUT? —");
        caption(c,"Selecione posições e pressione Aplicar. A seleção não é uma leitura física.");
        for(int i=0;i<24;i++){
            if(i%6==0)r=row(c);
            ToggleButton b=new ToggleButton(this);String name=String.format(Locale.US,"%02d",i+1);
            b.setTextOff(name+"\n0");b.setTextOn(name+"\n1");b.setTextSize(13);b.setAllCaps(false);b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(0,0,0,0);b.setGravity(Gravity.CENTER);
            b.setStateListAnimator(null);bits[i]=b;paintBit(b);
            b.setOnCheckedChangeListener((v,checked)->{paintBit(b);updateBits();});
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(48),1);lp.setMargins(dp(2),dp(3),dp(2),dp(3));r.addView(b,lp);
        }
        r=row(c);button(r,"Todas ON",()->{for(ToggleButton b:bits)b.setChecked(true);},false);button(r,"Todas OFF",()->{for(ToggleButton b:bits)b.setChecked(false);},false);button(r,"OUT?",()->send("OUT?"),true);
        Button apply=button(c,"Aplicar saídas",()->confirmSend("OUT:"+bitString()),true);styleButton(apply,true,true);
        c=card(root);heading(c,"Entradas digitais",17);inputSummary=caption(c,"Sem leitura — 16 posições");
        for(int i=0;i<16;i++){if(i%8==0)r=row(c);TextView t=text(String.format(Locale.US,"○\n%02d",i+1),12);t.setGravity(Gravity.CENTER);t.setTextColor(muted);paint(t,elevated,9,edge);leds[i]=t;
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(48),1);lp.setMargins(dp(2),dp(3),dp(2),dp(3));r.addView(t,lp);}
        button(c,"Ler entradas · IN?",()->send("IN?"),true);
        Button reset=button(root,"RESET GERAL",()->confirmSend("RESET"),true);paint(reset,surface,12,Color.rgb(184,64,72));reset.setTextColor(dark?Color.rgb(255,150,150):Color.rgb(167,35,49));
        caption(root,"Bancada isolada. Perda de USB não garante desligamento.");

        root=newPage(1);c=card(root);heading(c,"Programas automáticos",20);caption(c,"Escolha um padrão ou edite uma sequência TEXTO.");
        button(c,"Walking Bit  ·  uma posição em 1",()->generatePattern(0),false);
        button(c,"Walking Zero  ·  uma posição em 0",()->generatePattern(1),false);
        button(c,"Alternados  ·  0x55 / 0xAA",()->generatePattern(2),false);
        button(c,"Burn-in  ·  padrão repetitivo",()->generatePattern(3),false);
        button(c,"Teste de comunicação  ·  PING",()->script.setText("PING | PONG\nWAIT 250\nPING | PONG"),false);
        c=card(root);heading(c,"Parâmetros do teste",17);caption(c,"Resposta de sucesso para OUT (regex)");expectedOk=edit(c,"OK","OK",false,false);
        caption(c,"Intervalo entre etapas (ms)");delay=edit(c,"500","500",true,false);
        caption(c,"Repetições (1–1000)");repetitions=edit(c,"1","1",true,false);
        c=card(root);heading(c,"Editor de sequência",17);caption(c,"COMANDO | regex da resposta completa. WAIT 1000 aguarda 1 s. # inicia comentário.");
        script=edit(c,getPreferences(0).getString("script","PING | PONG\nWAIT 250\nPING | PONG"),"Sequência de teste",false,true);
        r=row(c);button(r,"Salvar",()->{try{Program.parse(script.getText().toString());getPreferences(0).edit().putString("script",script.getText().toString()).apply();toast("Programa salvo");}catch(Exception e){toast(e.getMessage());}},false);
        button(r,"Validar",()->{try{toast(Program.parse(script.getText().toString()).size()+" etapas válidas");}catch(Exception e){toast(e.getMessage());}},false);
        Button run=button(c,"Executar programa",this::confirmProgram,true);styleButton(run,true,true);
        caption(c,"Erros e timeout interrompem a execução. Parar não desliga automaticamente as saídas.");

        root=newPage(2);c=card(root);heading(c,"Terminal Serial",20);caption(c,"Transmissão literal · respostas do Arduino");
        r=row(c);button(r,"HELP",()->send("HELP"),true);button(r,"PING",()->send("PING"),true);
        terminal=edit(c,"","Digite um comando da API",false,false);
        button(c,"Enviar comando",()->confirmSend(terminal.getText().toString()),true);
        logScroll=new ScrollView(this);log=new TextView(this);log.setTextIsSelectable(true);log.setTextColor(Color.rgb(158,232,187));log.setTextSize(12);log.setTypeface(Typeface.MONOSPACE);log.setPadding(dp(10),dp(10),dp(10),dp(10));
        paint(logScroll,Color.rgb(9,18,27),12,0);logScroll.addView(log);c.addView(logScroll,new LinearLayout.LayoutParams(-1,dp(320)));
        r=row(c);button(r,"Limpar",()->log.setText(""),false);button(r,"Copiar log",()->{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("SEF100 Serial",log.getText()));toast("Registro copiado");},false);

        root=newPage(3);c=card(root);heading(c,"Comunicação USB",20);caption(c,"Baud rate · confirme no Serial.begin");
        baud=edit(c,getPreferences(0).getString("baud",""),"Ex.: 115200",true,false);
        caption(c,"Serial 8N1 · terminador de transmissão");ending=spinner(c,"LF","CRLF","CR");
        caption(c,"Timeout de resposta (ms)");timeout=edit(c,"2000","2000",true,false);
        button(c,"Salvar configuração",()->{try{number(baud,300,2000000);number(timeout,100,60000);getPreferences(0).edit().putString("baud",baud.getText().toString()).apply();toast("Configuração salva");}catch(Exception e){toast(e.getMessage());}},false);
        c=card(root);heading(c,"Aparência",17);button(c,dark?"Usar tema claro":"Usar tema escuro",()->{if(connected||busy||requesting){toast("Desconecte antes de mudar o tema");return;}getPreferences(0).edit().putBoolean("dark",!dark).apply();recreate();},false);
        caption(c,"SEF100 Diagnostic · v0.3.0 · sem alteração do firmware");
        caption(c,"Telemetria: números com unidade V, mV, A, mA, W ou mW são reconhecidos nas respostas. Campos ausentes permanecem —. O terminal exibe o retorno integral.");
        showPage(0);
    }
    private void paintModels(){for(int i=0;i<4;i++)if(models[i]!=null)styleButton(models[i],modelNames[i].equals(chosenModel),false);}
    private void paintBit(ToggleButton b){paint(b,b.isChecked()?green:elevated,10,b.isChecked()?0:edge);b.setTextColor(b.isChecked()?Color.WHITE:muted);}
    private void updateBits(){if(outputLabel!=null&&bits[23]!=null){int n=0;for(ToggleButton b:bits)if(b.isChecked())n++;outputLabel.setText(n+"/24 selecionadas · proposta local");}}
    private void generatePattern(int kind){
        if(!profileApproved){toast("Confira e habilite o perfil da API na aba Manual");return;}
        try{
            int ms=number(delay,0,60000);String regex=expectedOk.getText().toString();Pattern.compile(regex);
            StringBuilder p=new StringBuilder("# Revise o padrão, ordem dos bits e condição da bancada\n");
            if(kind==0||kind==1){for(int i=0;i<24;i++){String b=Program.bitPattern(24,i);if(kind==1)b=b.replace('0','x').replace('1','0').replace('x','1');p.append("OUT:").append(b).append(" | ").append(regex).append("\nWAIT ").append(ms).append('\n');}}
            else {String[] patterns=kind==2?new String[]{"010101010101010101010101","101010101010101010101010"}:new String[]{"000000000000000000000000","010101010101010101010101","101010101010101010101010"};
                for(String b:patterns)p.append("OUT:").append(b).append(" | ").append(regex).append("\nWAIT ").append(ms).append('\n');
                if(kind==3)repetitions.setText("100");}
            p.append("OUT:").append(Program.bitPattern(24,-1)).append(" | ").append(regex);Program.parse(p.toString());script.setText(p.toString());
        }catch(Exception e){toast(e.getMessage());}
    }
    private void clearReadings(){
        readOut=null;readIn=null;outRead.setText("Último OUT? —");modelRead.setText("Modelo —");ack.setText("ACK  —");ack.setTextColor(muted);
        volt.setText("—");amp.setText("—");watt.setText("—");chart.samples.clear();chart.invalidate();paintInputs();
    }
    private void paintInputs(){
        int count=0;for(int i=0;i<16;i++){boolean known=readIn!=null,on=known&&readIn.charAt(i)=='1';if(on)count++;
            TextView t=leds[i];t.setText((known?(on?"●":"○"):"—")+String.format(Locale.US,"\n%02d",i+1));t.setTextColor(on?green:muted);paint(t,elevated,9,on?green:edge);}
        inputSummary.setText(readIn==null?"Sem leitura — 16 posições":count+"/16 bits em 1 · última leitura");
    }
    private void invalidateFor(String cmd){
        if(cmd.equals("RESET")||cmd.startsWith("MODEL:")||(!cmd.endsWith("?")&&!cmd.equals("PING")&&!cmd.equals("HELP"))){clearReadings();}
        else if(cmd.equals("IN?")){readIn=null;paintInputs();}
        else if(cmd.equals("OUT?")){readOut=null;outRead.setText("Último OUT? —");}
        else if(cmd.equals("ACK?")){ack.setText("ACK  —");ack.setTextColor(muted);}
        else if(cmd.equals("MODEL?")){modelRead.setText("Modelo —");}
        else if(cmd.equals("CURRENT?")){volt.setText("—");amp.setText("—");watt.setText("—");}
    }
    private void acceptResponse(String command,List<String> lines){
        if(!connected)return;
        String cmd=command.trim().toUpperCase(Locale.ROOT);
        for(String line:lines){
            String b;
            if(cmd.equals("IN?")&&(b=Readings.bits(line,"IN",16))!=null){readIn=b;paintInputs();}
            if(cmd.equals("OUT?")&&(b=Readings.bits(line,"OUT",24))!=null){readOut=b;outRead.setText("Último OUT? "+b);}
            if(cmd.equals("ACK?")&&(b=Readings.ack(line))!=null){ack.setText("ACK  "+b);ack.setTextColor(b.equals("LOW")?green:Color.rgb(220,105,82));}
            if(cmd.equals("MODEL?")&&(b=Readings.model(line))!=null)modelRead.setText("Modelo  "+b);
        }
        if(cmd.equals("CURRENT?")){
            Readings.Metrics m=Readings.metrics(lines);
            if(m.voltage!=null)volt.setText(Readings.format(m.voltage));
            if(m.current!=null){amp.setText(Readings.format(m.current));chart.add(m.current);}
            if(m.power!=null)watt.setText(Readings.format(m.power));
        }
    }
    private final class CurrentChart extends View{
        final ArrayList<Double> samples=new ArrayList<>();final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        CurrentChart(){super(MainActivity.this);setContentDescription("Gráfico da corrente medida");}
        void add(double v){samples.add(v);if(samples.size()>60)samples.remove(0);setContentDescription("Última corrente: "+Readings.format(v)+" mA");invalidate();}
        @Override protected void onDraw(Canvas c){super.onDraw(c);float left=dp(8),top=dp(12),right=getWidth()-dp(8),bottom=getHeight()-dp(12);
            pen.setStrokeWidth(dp(1));pen.setColor(edge);for(int i=0;i<4;i++){float y=top+(bottom-top)*i/3f;c.drawLine(left,y,right,y,pen);}
            if(samples.isEmpty()){pen.setColor(muted);pen.setTextSize(dp(12));c.drawText("Sem amostras",left+dp(8),(top+bottom)/2,pen);return;}
            double lo=Collections.min(samples),hi=Collections.max(samples);if(hi==lo){lo-=1;hi+=1;}
            pen.setColor(green);pen.setStrokeWidth(dp(2));float x0=left,y0=bottom-(float)((samples.get(0)-lo)/(hi-lo))*(bottom-top);
            c.drawCircle(x0,y0,dp(2),pen);
            for(int i=1;i<samples.size();i++){float x=left+(right-left)*i/(samples.size()-1),y=bottom-(float)((samples.get(i)-lo)/(hi-lo))*(bottom-top);c.drawLine(x0,y0,x,y,pen);x0=x;y0=y;}
        }
    }
    private String bitString(){StringBuilder b=new StringBuilder(24); for(ToggleButton t:bits)b.append(t.isChecked()?'1':'0'); return b.toString();}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private int number(EditText e,int lo,int hi){int n;try{n=Integer.parseInt(e.getText().toString());}catch(NumberFormatException x){throw new IllegalArgumentException("Informe um número válido");}if(n<lo||n>hi)throw new IllegalArgumentException("Valor deve estar entre "+lo+" e "+hi);return n;}
    private void updateButtons(){
        connect.setEnabled(!connected&&!busy&&!requesting);disconnect.setEnabled(connected&&!busy);halt.setEnabled(busy&&connected);halt.setVisibility(busy&&connected?View.VISIBLE:View.GONE);
        for(View v:controls)v.setEnabled(connected&&!busy);
        baud.setEnabled(!connected&&!busy&&!requesting);ending.setEnabled(!busy);
        profile.setVisibility(profileApproved?View.GONE:View.VISIBLE);profile.setEnabled(connected&&!busy);panel.setVisibility(profileApproved?View.VISIBLE:View.GONE);
        // Escritas e consultas específicas exigem perfil confirmado; terminal continua independente.
        for(View v:controls){if(v instanceof Button){String t=((Button)v).getText().toString();
            if(t.equals("ACK?")||t.equals("Consumo")||t.equals("OUT?")||t.equals("Aplicar saídas")||t.equals("Ler entradas · IN?")||t.equals("RESET GERAL"))v.setEnabled(connected&&!busy&&profileApproved);
        }}
        link.setText(connected?"USB ON":"USB OFF");link.setTextColor(connected?green:muted);
        auto.setEnabled(connected&&profileApproved);if(!connected){auto.setChecked(false);clearReadings();profileApproved=false;profile.setVisibility(View.VISIBLE);panel.setVisibility(View.GONE);}
        for(View v:controls)v.setAlpha(v.isEnabled()?1f:0.46f);
    }
    private void append(String line){ui(()->{String s=log.getText().toString()+line+"\n";if(s.length()>36000)s=s.substring(s.length()-30000);log.setText(s);logScroll.post(()->logScroll.fullScroll(View.FOCUS_DOWN));});}
    private void chooseDevice(){
        try {
            int speed=number(baud,300,2000000);
            List<UsbSerialDriver> drivers=UsbSerialProber.getDefaultProber().findAllDrivers(usb);
            if(drivers.isEmpty()){toast("Nenhuma interface serial USB reconhecida. Confira OTG e cabo.");return;}
            String[] labels=new String[drivers.size()]; for(int i=0;i<drivers.size();i++){UsbDevice d=drivers.get(i).getDevice();labels[i]=String.format(Locale.US,"%04X:%04X — %s",d.getVendorId(),d.getProductId(),d.getDeviceName());}
            new AlertDialog.Builder(this).setTitle("Escolha o Arduino USB").setItems(labels,(dialog,index)->{
                UsbDevice d=drivers.get(index).getDevice(); pendingId=d.getDeviceId();pendingBaud=speed;
                getPreferences(0).edit().putString("baud",String.valueOf(speed)).apply();
                if(usb.hasPermission(d)){open(d,speed);return;}
                requesting=true; updateButtons();
                Intent intent=new Intent(PERMISSION).setPackage(getPackageName());
                int flags=PendingIntent.FLAG_UPDATE_CURRENT|(Build.VERSION.SDK_INT>=31?PendingIntent.FLAG_MUTABLE:0);
                try{usb.requestPermission(d,PendingIntent.getBroadcast(this,0,intent,flags));}
                catch(Exception ex){requesting=false;updateButtons();toast(ex.toString());}
            }).show();
        }catch(Exception e){toast(e.getMessage());}
    }
    private void open(UsbDevice d,int speed){
        busy=true;detached=false;stop.set(false);selectedId=d.getDeviceId();status.setText("Abrindo porta USB…");updateButtons();
        io.execute(()->{
            try {
                UsbSerialDriver driver=UsbSerialProber.getDefaultProber().probeDevice(d);
                if(driver==null || driver.getPorts().isEmpty())throw new IOException("Driver não encontrado");
                connection=usb.openDevice(d);if(connection==null)throw new IOException("Não foi possível abrir USB");
                port=driver.getPorts().get(0);port.open(connection);port.setParameters(speed,8,UsbSerialPort.STOPBITS_1,UsbSerialPort.PARITY_NONE);
                deviceId=d.getDeviceId();framer.reset();received.clear();
                if(detached)throw new IOException("USB removido");
                ui(()->{connected=true;busy=false;status.setText("USB conectado · "+speed+" baud · nenhum comando automático");updateButtons();});
                append("[USB aberto; aguarde eventual reinicialização do Mega]");
            }catch(Exception e){failConnection(e);}
        });
    }
    private void closePort(){if(port!=null){try{port.close();}catch(Exception ignored){} port=null;}if(connection!=null){try{connection.close();}catch(Exception ignored){}connection=null;}deviceId=-1;received.clear();framer.reset();}
    private void failConnection(Exception e){closePort();stop.set(true);append("[Falha USB: "+e+"]");ui(()->{busy=false;connected=false;selectedId=-1;status.setText("Falha USB — estado físico desconhecido");updateButtons();});}
    private void disconnect(){stop.set(true);busy=true;updateButtons();io.execute(()->{closePort();ui(()->{connected=false;busy=false;selectedId=-1;status.setText("Desconectado — estado físico não confirmado");updateButtons();});});}
    private String suffix(){int i=ending.getSelectedItemPosition();return i==1?"\r\n":i==2?"\r":"\n";}
    private void read(int millis)throws IOException{
        if(port==null||detached)throw new IOException("Porta indisponível");int n=port.read(rx,millis);
        if(n>0)framer.accept(rx,n,line->{append("RX  "+line);if(received.size()>=256)throw new IllegalStateException("Fila RX excedida");received.add(line);});
    }
    private void write(String cmd,String suffix)throws IOException{if(port==null||detached)throw new IOException("Porta indisponível");port.write((cmd+suffix).getBytes(StandardCharsets.US_ASCII),1500);append("TX  "+cmd);}
    private void confirmSend(String cmd){
        try {Program.validateCommand(cmd);}catch(Exception e){toast(e.getMessage());return;}
        new AlertDialog.Builder(this).setTitle("Enviar ao hardware?").setMessage(cmd+"\n\nConfirme que o comando é válido e seguro na bancada.").setNegativeButton("Cancelar",null).setPositiveButton("Enviar",(d,w)->send(cmd)).show();
    }
    private void send(String cmd){
        if(!connected||busy)return;
        try{Program.validateCommand(cmd);}catch(Exception e){toast(e.getMessage());return;}
        String end=suffix();int limit;
        try{limit=number(timeout,100,60000);}catch(Exception e){toast(e.getMessage());return;}
        boolean wasPolling=polling;polling=false;
        invalidateFor(cmd.trim().toUpperCase(Locale.ROOT));
        busy=true;stop.set(false);updateButtons();
        io.execute(()->{
            try{
                List<String> response=new ArrayList<>();
                checkStop();String request=Program.validateCommand(cmd);
                prepareTransaction();checkStop();write(request,end);
                long deadline=SystemClock.elapsedRealtime()+limit; boolean seen=false, rejected=false; long lastLine=0;
                while(SystemClock.elapsedRealtime()<deadline){
                    checkStop();read((int)Math.min(50,Math.max(1,deadline-SystemClock.elapsedRealtime())));
                    if(seen && received.isEmpty() && !framer.hasPartialLine() && SystemClock.elapsedRealtime()-lastLine>=250)break;
                    while(!received.isEmpty()){
                        String line=received.removeFirst();
                        response.add(line);
                        seen=true; lastLine=SystemClock.elapsedRealtime();
                        if(line.matches("(?i)^\\s*(ERROR|ERR)(?:\\b|:).*"))rejected=true;
                    }
                }
                if(!seen){closePort();ui(()->{connected=false;selectedId=-1;});}
                String result=rejected?"Firmware retornou erro — confira o terminal":seen?"Resposta recebida — confira o terminal":"Timeout — resposta não confirmada";
                append("["+result+"]");boolean good=seen&&!rejected;
                ui(()->{busy=false;if(good)acceptResponse(cmd,response);else if(wasPolling)auto.setChecked(false);if(!wasPolling||!good)status.setText(result);updateButtons();});
            }catch(InterruptedException e){closePort();ui(()->{connected=false;selectedId=-1;busy=false;status.setText("Interrompido — reconecte; estado físico desconhecido");updateButtons();});}
            catch(IOException e){failConnection(e);}
            catch(Exception e){closePort();append("[Erro: "+e.getMessage()+"]");ui(()->{connected=false;selectedId=-1;busy=false;status.setText("Transação abortada — reconecte e confira o terminal");updateButtons();});}
        });
    }
    private void prepareTransaction() throws Exception {
        received.clear();long until=SystemClock.elapsedRealtime()+1000;
        while(SystemClock.elapsedRealtime()<until){
            checkStop();read(50);
            if(received.isEmpty() && !framer.hasPartialLine())return;
            received.clear();
        }
        throw new IllegalStateException("RX não ficou silenciosa; sincronização incerta");
    }
    private void confirmProgram(){
        if(!connected||busy)return;
        try{
            List<Program.Step> steps=Program.parse(script.getText().toString());
            int limit=number(timeout,100,60000), count=number(repetitions,1,1000);String end=suffix();
            new AlertDialog.Builder(this).setTitle("Executar "+steps.size()+" etapas × "+count+"?")
                    .setMessage("O programa envia comandos reais. Confira sintaxe, respostas, ordem dos bits e condição da bancada. Parar não desliga automaticamente as saídas.")
                    .setNegativeButton("Cancelar",null).setPositiveButton("Executar",(d,w)->runProgram(steps,limit,count,end)).show();
        }catch(Exception e){toast(e.getMessage());}
    }
    private void checkStop()throws InterruptedException{if(stop.get()||detached||Thread.currentThread().isInterrupted())throw new InterruptedException("Interrompido");}
    private void runProgram(List<Program.Step> steps,int limit,int count,String end){
        if(!connected||busy)return;auto.setChecked(false);clearReadings();busy=true;stop.set(false);updateButtons();status.setText("Programa em execução");
        io.execute(()->{
            String result="Programa concluído (respostas conferidas, não validação elétrica)";
            try{
                for(int rep=1;rep<=count;rep++)for(int i=0;i<steps.size();i++){
                    checkStop();Program.Step step=steps.get(i);int n=i+1,cycle=rep;
                    ui(()->status.setText("Ciclo "+cycle+"/"+count+" · etapa "+n+"/"+steps.size()));
                    if(step.command==null){long until=SystemClock.elapsedRealtime()+step.waitMs;while(SystemClock.elapsedRealtime()<until){checkStop();read((int)Math.min(50,Math.max(1,until-SystemClock.elapsedRealtime())));received.clear();}continue;}
                    // Uma transação de texto de cada vez; valida a linha de resposta.
                    String request=Program.validateCommand(step.command);
                    prepareTransaction();checkStop();write(request,end);
                    long deadline=SystemClock.elapsedRealtime()+limit;boolean matched=false;
                    while(SystemClock.elapsedRealtime()<deadline&&!matched){checkStop();read((int)Math.min(50,Math.max(1,deadline-SystemClock.elapsedRealtime())));
                        while(!received.isEmpty()){
                            String line=received.removeFirst();
                            if(line.matches("(?i)^\\s*(ERROR|ERR)(?:\\b|:).*"))throw new IllegalStateException("Firmware respondeu erro: "+line);
                            if(step.expected.matcher(line).matches()){matched=true;break;}
                        }
                    }
                    if(!matched)throw new IllegalStateException("Timeout na etapa "+n+": "+step.command);
                }
            }catch(InterruptedException e){closePort();ui(()->{connected=false;selectedId=-1;});result="Programa interrompido — reconecte; estado físico não confirmado";}
             catch(IOException e){failConnection(e);return;}
             catch(Exception e){closePort();ui(()->{connected=false;selectedId=-1;});result="Programa abortado: "+e.getMessage()+" — reconecte; estado físico não confirmado";}
            String message=result;append("["+message+"]");ui(()->{busy=false;status.setText(message);updateButtons();});
        });
    }
    @Override protected void onStart(){super.onStart();foreground=true;}
    @Override protected void onStop(){super.onStop();foreground=false;stop.set(true);if(auto!=null)auto.setChecked(false);}
    @Override protected void onDestroy(){destroyed=true;monitor.removeCallbacks(pollTick);stop.set(true);unregisterReceiver(usbEvents);io.execute(this::closePort);io.shutdown();super.onDestroy();}
}
