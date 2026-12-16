package br.com.sef100.diagnostic;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.*;
import android.graphics.Color;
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
    }
    private int dp(int v) { return (int)(v*getResources().getDisplayMetrics().density+0.5f); }
    private void ui(Runnable r) { runOnUiThread(() -> {if (!destroyed) r.run();}); }
    private TextView text(String s,int size) {
        TextView t=new TextView(this); t.setText(s); t.setTextSize(size); t.setPadding(0,dp(5),0,dp(5)); return t;
    }
    private void title(String s) { TextView t=text(s,20); t.setTextColor(Color.rgb(112,211,211)); root.addView(t); }
    private LinearLayout row(LinearLayout parent) { LinearLayout r=new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL); parent.addView(r); return r; }
    private Button button(LinearLayout parent,String caption,Runnable task,boolean controlled) {
        Button b=new Button(this); b.setText(caption); b.setAllCaps(false); b.setOnClickListener(v -> task.run());
        if(parent.getOrientation()==LinearLayout.HORIZONTAL) parent.addView(b,new LinearLayout.LayoutParams(0,-2,1)); else parent.addView(b,new LinearLayout.LayoutParams(-1,-2));
        if(controlled) controls.add(b); return b;
    }
    private EditText edit(LinearLayout parent,String value,String hint,boolean numeric,boolean multi) {
        EditText e=new EditText(this); e.setHint(hint); e.setText(value);
        e.setInputType(numeric?InputType.TYPE_CLASS_NUMBER:(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS|(multi?InputType.TYPE_TEXT_FLAG_MULTI_LINE:0)));
        e.setSingleLine(!multi); if(multi) { e.setMinLines(5); e.setGravity(Gravity.TOP); }
        parent.addView(e,new LinearLayout.LayoutParams(-1,-2)); return e;
    }
    private Spinner spinner(LinearLayout parent,String... values) {
        Spinner s=new Spinner(this); ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,values);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item); s.setAdapter(a); parent.addView(s); return s;
    }
    private void buildUi() {
        ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true);
        root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setPadding(dp(16),dp(20),dp(16),dp(24));
        // Evita sobreposição pelas barras do sistema em Android 15+.
        root.setOnApplyWindowInsetsListener((v,i) -> {v.setPadding(dp(16)+i.getSystemWindowInsetLeft(),dp(12)+i.getSystemWindowInsetTop(),dp(16)+i.getSystemWindowInsetRight(),dp(16)+i.getSystemWindowInsetBottom()); return i;});
        scroll.addView(root); setContentView(scroll);
        title("SEF100 / Diagnostic"); root.addView(text("USB SERIAL · versão 0.2 · modo TEXTO",12));
        status=text("Desconectado",16); root.addView(status);
        root.addView(text("Baud rate (confirme no Serial.begin)",13));
        baud=edit(root,getPreferences(0).getString("baud",""),"Ex.: 115200",true,false);
        root.addView(text("Formato serial: 8N1 · delimitador TX",13)); ending=spinner(root,"LF","CRLF","CR");
        LinearLayout r=row(root); connect=button(r,"Conectar USB",this::chooseDevice,false); disconnect=button(r,"Desconectar",this::disconnect,false);
        title("Terminal Serial"); root.addView(text("Envio de comandos em texto. Confira o retorno do firmware antes de qualquer escrita.",13));
        terminal=edit(root,"","Comando",false,false);
        button(root,"Enviar literal",() -> confirmSend(terminal.getText().toString()),true);
        r=row(root); button(r,"HELP",() -> send("HELP"),true); button(r,"PING",() -> send("PING"),true);
        logScroll=new ScrollView(this); log=new TextView(this); log.setTextIsSelectable(true); log.setTextSize(12); log.setTypeface(android.graphics.Typeface.MONOSPACE);
        log.setPadding(dp(8),dp(8),dp(8),dp(8)); log.setBackgroundColor(Color.rgb(22,28,32));
        logScroll.addView(log); root.addView(logScroll,new LinearLayout.LayoutParams(-1,dp(220)));
        button(root,"Limpar registro",() -> log.setText(""),false);
        title("Controle manual — perfil de referência");
        root.addView(text("Comandos históricos, ainda não conferidos no .ino atual. Desabilitados até você confirmar a sintaxe no HELP. Os bits são posições da string, não canais físicos mapeados.",13));
        profile=button(root,"Habilitar perfil após conferência",() -> new AlertDialog.Builder(this).setTitle("Perfil provisório")
                .setMessage("Confira MODEL, OUT, IN?, ACK?, RESET e CURRENT? no firmware, inclusive ordem dos bits. Use apenas bancada isolada. Nenhum estado será presumido pelo aplicativo.")
                .setNegativeButton("Cancelar",null).setPositiveButton("Conferi",(d,w)->{profileApproved=true; panel.setVisibility(View.VISIBLE); profile.setVisibility(View.GONE);}).show(),true);
        panel=new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL); panel.setVisibility(View.GONE); root.addView(panel);
        model=spinner(panel,"P12","P7","P6","P2");
        r=row(panel); button(r,"Consultar modelo",() -> send("MODEL?"),true); button(r,"Aplicar modelo",() -> confirmSend("MODEL:"+model.getSelectedItem()),true);
        outputLabel=text("OUT: 000000000000000000000000 (proposta local)",13); panel.addView(outputLabel);
        for(int i=0;i<24;i++) {
            if(i%6==0) r=row(panel);
            ToggleButton b=new ToggleButton(this); String name=String.format(Locale.US,"%02d",i+1); b.setTextOff(name+":0"); b.setTextOn(name+":1"); b.setChecked(false);
            b.setOnCheckedChangeListener((v,c)->updateBits()); bits[i]=b;
            r.addView(b,new LinearLayout.LayoutParams(0,dp(48),1));
        }
        r=row(panel); button(r,"Zerar proposta",()->{for(ToggleButton b:bits)b.setChecked(false);},false);
        button(r,"Aplicar OUT",()->confirmSend("OUT:"+bitString()),true);
        r=row(panel); button(r,"OUT?",()->send("OUT?"),true); button(r,"IN?",()->send("IN?"),true); button(r,"ACK?",()->send("ACK?"),true);
        r=row(panel); button(r,"CURRENT?",()->send("CURRENT?"),true); button(r,"RESET",()->confirmSend("RESET"),true);
        title("Programas automáticos");
        root.addView(text("Uma etapa por linha: COMANDO | regex da resposta completa. WAIT 1000 aguarda 1 segundo. # inicia comentário. Qualquer timeout ou erro interrompe o programa.",13));
        script=edit(root,getPreferences(0).getString("script","PING | PONG\nWAIT 250\nPING | PONG"),"Sequência de teste",false,true);
        root.addView(text("Timeout de resposta (ms)",13)); timeout=edit(root,"2000","2000",true,false);
        root.addView(text("Repetições (1–1000)",13)); repetitions=edit(root,"1","1",true,false);
        r=row(root); button(r,"Salvar programa",()->{try{Program.parse(script.getText().toString());getPreferences(0).edit().putString("script",script.getText().toString()).apply(); toast("Programa salvo");}catch(Exception e){toast(e.getMessage());}},false);
        button(r,"Exemplo PING",()->script.setText("PING | PONG\nWAIT 250\nPING | PONG"),false);
        root.addView(text("Gerador de padrão Walking Bit (perfil de referência; revisar antes de executar)",13));
        expectedOk=edit(root,"OK","Regex de sucesso OUT",false,false);
        delay=edit(root,"500","Intervalo ms",true,false);
        button(root,"Gerar programa OUT",()->{
            if(!profileApproved){toast("Confirme o perfil manual primeiro");return;}
            try {int ms=number(delay,0,60000); String regex=expectedOk.getText().toString(); Pattern.compile(regex);
                StringBuilder p=new StringBuilder("# Posições na string OUT, não pinagem física\n");
                for(int i=0;i<24;i++)p.append("OUT:").append(Program.bitPattern(24,i)).append(" | ").append(regex).append("\nWAIT ").append(ms).append('\n');
                p.append("OUT:").append(Program.bitPattern(24,-1)).append(" | ").append(regex);
                Program.parse(p.toString());script.setText(p.toString());
            }catch(Exception e){toast(e.getMessage());}
        },false);
        r=row(root);button(r,"Executar programa",this::confirmProgram,true); halt=button(r,"Parar",()->{stop.set(true); status.setText("Interrompendo — verifique estado físico");},false);
        root.addView(text("Parar, desconectar ou perder USB não garante desligamento das saídas. Não há RESET automático. Não use em máquina em produção.",13));
    }
    private void updateBits(){if(outputLabel!=null && bits[23]!=null)outputLabel.setText("OUT: "+bitString()+" (proposta local)");}
    private String bitString(){StringBuilder b=new StringBuilder(24); for(ToggleButton t:bits)b.append(t.isChecked()?'1':'0'); return b.toString();}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private int number(EditText e,int lo,int hi){int n;try{n=Integer.parseInt(e.getText().toString());}catch(NumberFormatException x){throw new IllegalArgumentException("Informe um número válido");}if(n<lo||n>hi)throw new IllegalArgumentException("Valor deve estar entre "+lo+" e "+hi);return n;}
    private void updateButtons(){connect.setEnabled(!connected&&!busy&&!requesting);disconnect.setEnabled(connected&&!busy);halt.setEnabled(busy&&connected);for(View v:controls)v.setEnabled(connected&&!busy);baud.setEnabled(!connected&&!busy&&!requesting);ending.setEnabled(!busy);}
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
        busy=true;stop.set(false);updateButtons();
        io.execute(()->{
            try{
                checkStop();String request=Program.validateCommand(cmd);
                prepareTransaction();checkStop();write(request,end);
                long deadline=SystemClock.elapsedRealtime()+limit; boolean seen=false, rejected=false; long lastLine=0;
                while(SystemClock.elapsedRealtime()<deadline){
                    checkStop();read((int)Math.min(50,Math.max(1,deadline-SystemClock.elapsedRealtime())));
                    if(seen && received.isEmpty() && !framer.hasPartialLine() && SystemClock.elapsedRealtime()-lastLine>=250)break;
                    while(!received.isEmpty()){
                        String line=received.removeFirst();
                        seen=true; lastLine=SystemClock.elapsedRealtime();
                        if(line.matches("(?i)^\\s*(ERROR|ERR)(?:\\b|:).*"))rejected=true;
                    }
                }
                if(!seen){closePort();ui(()->{connected=false;selectedId=-1;});}
                String result=rejected?"Firmware retornou erro — confira o terminal":seen?"Resposta recebida — confira o terminal":"Timeout — resposta não confirmada";
                append("["+result+"]");ui(()->{busy=false;status.setText(result);updateButtons();});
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
        if(!connected||busy)return;busy=true;stop.set(false);updateButtons();status.setText("Programa em execução");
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
    @Override protected void onStop(){super.onStop();stop.set(true);}
    @Override protected void onDestroy(){destroyed=true;stop.set(true);unregisterReceiver(usbEvents);io.execute(this::closePort);io.shutdown();super.onDestroy();}
}
