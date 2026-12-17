package br.com.sef100.diagnostic;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.hardware.usb.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import com.hoho.android.usbserial.driver.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Casca nativa permanente: transporte serial, permissões, atualização e recuperação. */
public final class LabActivity extends Activity {
    private final ExecutorService serial=Executors.newSingleThreadExecutor(), updates=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final LineFramer framer=new LineFramer();
    private final ArrayDeque<String> lines=new ArrayDeque<>();
    private final byte[] rx=new byte[4096];
    private UsbManager usb;private UsbSerialPort port;private UsbDeviceConnection connection;
    private WebView web;private TextView banner;private Button menu,disconnect,connect;
    private LabBundle bundles;private volatile LabBundle.Page current;
    private static final String LOCAL_URL="https://appassets.androidplatform.net/sef100/index.html";
    private static final String CSP="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; connect-src 'none'; frame-src 'none'; object-src 'none'; worker-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'";
    private LinearLayout root;
    private int loadGeneration;
    private volatile int generation;private volatile boolean foreground,destroyed;
    private boolean connected,opening,requesting,closing,busy,updating,pageReady,selecting,resumed;
    private long permissionDeadline;
    private int permissionGeneration;
    private final ArrayDeque<String> usbTrace=new ArrayDeque<>();
    private long attemptStarted;
    private boolean permissionDenied;
    private long permissionDeniedAt;
    private final Runnable permissionPoll=this::checkPermission;
    private final Runnable deferredOpen=this::openWhenReady;
    private SharedPreferences usbPrefs;
    private String terminator="LF";
    private int deviceId=-1,baud=0;private String suffix="\n";private UsbDevice deferred;
    private String permission(){return getPackageName()+".USB_PERMISSION";}
    private final BroadcastReceiver events=new BroadcastReceiver(){
        @Override public void onReceive(Context ctx,Intent intent){
            UsbDevice d=intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
            if(permission().equals(intent.getAction())){
                if(!requesting)return;
                if(intent.getIntExtra("lab_permission_generation",permissionGeneration)!=permissionGeneration)return;
                trace("Callback de permissão · has extra="+intent.hasExtra(UsbManager.EXTRA_PERMISSION_GRANTED)+" · concedida="+intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED,false));
                UsbDevice actual=null;for(UsbDevice x:usb.getDeviceList().values())if(x.getDeviceId()==deviceId)actual=x;
                if(d!=null&&d.getDeviceId()!=deviceId)return;
                if(actual!=null&&usb.hasPermission(actual)){permissionGranted(actual);}
                else if(intent.hasExtra(UsbManager.EXTRA_PERMISSION_GRANTED)&&!intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED,false)){
                    // Alguns aparelhos entregam o callback antes de hasPermission atualizar.
                    // Confirmar pelo UsbManager durante uma janela curta, sem novo pedido.
                    permissionDenied=true;permissionDeniedAt=SystemClock.elapsedRealtime();checkPermission();
                }else{checkPermission();}
            }else if(UsbManager.ACTION_USB_DEVICE_DETACHED.equals(intent.getAction())&&d!=null&&d.getDeviceId()==deviceId){
                disconnect("USB removido; estado físico desconhecido");
            }
        }
    };
    @Override public void onCreate(Bundle b){
        super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        usb=(UsbManager)getSystemService(USB_SERVICE);bundles=new LabBundle(this);
        usbPrefs=getSharedPreferences("usb-settings",MODE_PRIVATE);baud=usbPrefs.getInt("baud",0);terminator=usbPrefs.getString("ending","LF");
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(Color.rgb(13,21,34));
        root.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;});
        banner=new TextView(this);banner.setTextColor(Color.rgb(190,211,231));banner.setTextSize(11);banner.setSingleLine(true);banner.setEllipsize(android.text.TextUtils.TruncateAt.END);banner.setPadding(dp(10),dp(3),dp(10),0);root.addView(banner);
        banner.setOnClickListener(v->showUsbTrace());
        LinearLayout usbButtons=new LinearLayout(this);usbButtons.setOrientation(LinearLayout.HORIZONTAL);root.addView(usbButtons);
        connect=button(usbButtons,"Conectar USB",()->chooseNative(0,""));
        disconnect=button(usbButtons,"Desconectar",()->disconnect("Desconectado; confira estado físico"));
        menu=button(usbButtons,"Lab ▾",this::showLabMenu);
        setContentView(root);
        IntentFilter own=new IntentFilter(permission()),detach=new IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if(Build.VERSION.SDK_INT>=33){registerReceiver(events,own,Context.RECEIVER_NOT_EXPORTED);registerReceiver(events,detach,Context.RECEIVER_EXPORTED);}else{registerReceiver(events,own);registerReceiver(events,detach);}
        try{load(bundles.load());}catch(Exception e){banner.setText("Interface indisponível: "+e.getMessage());}
        refresh();
    }
    private void createWeb(){
        web=new WebView(this);web.setBackgroundColor(Color.rgb(13,21,34));root.addView(web,new LinearLayout.LayoutParams(-1,0,1));
        WebSettings s=web.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setAllowFileAccessFromFileURLs(false);s.setAllowUniversalAccessFromFileURLs(false);s.setBlockNetworkLoads(false);s.setCacheMode(WebSettings.LOAD_NO_CACHE);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);s.setJavaScriptCanOpenWindowsAutomatically(false);s.setSupportMultipleWindows(false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}
            @Override public boolean shouldOverrideUrlLoading(WebView v,String u){return true;}
            @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
                // Servir somente o documento local autorizado. Não existe fallback para a rede.
                LabBundle.Page page=current;
                if(page!=null&&r.isForMainFrame()&&"GET".equals(r.getMethod())&&LOCAL_URL.equals(r.getUrl().toString())){
                    Map<String,String> headers=new HashMap<>();
                    headers.put("Cache-Control","no-store");
                    headers.put("Content-Security-Policy",CSP);
                    headers.put("X-Content-Type-Options","nosniff");
                    return new WebResourceResponse("text/html","UTF-8",200,"OK",headers,new ByteArrayInputStream(page.bytes));
                }
                return new WebResourceResponse("text/plain","UTF-8",403,"Blocked",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));
            }
            @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError e){
                if(r.isForMainFrame()&&v==web){pageReady=false;state("Falha ao carregar interface: "+e.getDescription());}
            }
            @Override public void onReceivedHttpError(WebView v,WebResourceRequest r,WebResourceResponse e){
                if(r.isForMainFrame()&&v==web){pageReady=false;state("Falha ao carregar interface: HTTP "+e.getStatusCode());}
            }
            @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail d){pageReady=false;disconnect("Interface interrompida");root.removeView(v);v.destroy();if(web==v)web=null;banner.setText("Interface interrompida. Use Original ou Anterior.");return true;}
        });
        web.addJavascriptInterface(new Bridge(),"NativeLab");
    }
    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private Button button(LinearLayout r,String text,Runnable action){Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextSize(12);b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(2),0,dp(2),0);b.setMinHeight(0);b.setMinimumHeight(0);r.addView(b,new LinearLayout.LayoutParams(0,dp(40),1));b.setOnClickListener(v->action.run());return b;}
    private void ui(Runnable r){main.post(()->{if(!destroyed)r.run();});}
    private void js(String method,JSONObject object){if(web!=null&&pageReady&&!destroyed)web.evaluateJavascript("window.LabHost&&window.LabHost."+method+"("+object.toString().replace("\u2028","\\u2028").replace("\u2029","\\u2029")+")",null);}
    private JSONObject obj(Object...kv){JSONObject j=new JSONObject();try{for(int i=0;i<kv.length;i+=2)j.put((String)kv[i],kv[i+1]);}catch(JSONException e){throw new IllegalStateException(e);}return j;}
    private void state(String message){
        String ver=current==null?"—":current.version;
        banner.setText("LAB 1.0.4 · UI "+ver+" · "+message);
        js("state",obj("connected",connected,"opening",opening||requesting||closing||selecting||deferred!=null,"message",message,"version",ver,"sha",current==null?"":current.sha,"nativeUsb",true,"nativeVersion","1.0.4","baud",baud,"ending",terminator));
    }
    private void refresh(){
        boolean safe=!connected&&!opening&&!requesting&&!closing&&!busy&&!updating&&!selecting&&deferred==null;
        menu.setEnabled(safe);connect.setEnabled(safe);disconnect.setEnabled(connected||opening||requesting||deferred!=null);
    }
    // O histórico permanece disponível inclusive após uma segunda tentativa.
    private synchronized void trace(String message){
        long elapsed=attemptStarted==0?0:SystemClock.elapsedRealtime()-attemptStarted;
        usbTrace.addLast("+"+elapsed+" ms | "+message);
        while(usbTrace.size()>120)usbTrace.removeFirst();
        android.util.Log.i("SEF100_USB",message);
    }
    private synchronized String traceText(){return String.join("\n",usbTrace);}
    private void showUsbTrace(){
        String history=traceText();
        String report=banner.getText()+"\n\n"+(history.isEmpty()?"Nenhuma tentativa registrada nesta sessão.":history);
        new AlertDialog.Builder(this).setTitle("Diagnóstico USB").setMessage(report)
          .setNeutralButton("Copiar",(d,w)->{
              android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
              clipboard.setPrimaryClip(ClipData.newPlainText("SEF100 USB",report));
          }).setPositiveButton("OK",null).show();
    }
    private void showLabMenu(){
        if(!menu.isEnabled())return;
        PopupMenu popup=new PopupMenu(this,menu);
        popup.getMenu().add(0,1,0,"Atualizar interface");
        popup.getMenu().add(0,2,1,"Restaurar anterior");
        popup.getMenu().add(0,3,2,"Restaurar original");
        popup.getMenu().add(0,4,3,"Diagnóstico USB");
        popup.setOnMenuItemClickListener(item->{switch(item.getItemId()){case 1:checkUpdate();return true;case 2:recover(false);return true;case 3:recover(true);return true;case 4:showUsbTrace();return true;default:return false;}});
        popup.show();
    }
    private void load(LabBundle.Page page){
        pageReady=false;
        // URL sintética servida pelo interceptador, com os bytes da versão armazenada.
        // Não usar loadDataWithBaseURL: o filtro anterior interceptava a URL data: e devolvia 403.
        if(web!=null){web.stopLoading();web.removeJavascriptInterface("NativeLab");root.removeView(web);web.destroy();web=null;}
        current=page;
        createWeb();
        final int token=++loadGeneration;
        state("Carregando interface…");
        web.loadUrl(LOCAL_URL);
        main.postDelayed(()->{if(!destroyed&&token==loadGeneration&&!pageReady)state("Interface não inicializou; use Original ou Anterior");},10000);
    }
    private void checkUpdate(){
        if(connected||opening||requesting||closing||busy||updating||selecting||deferred!=null)return;
        updating=true;refresh();state("Consultando GitHub…");
        updates.execute(()->{try{LabBundle.Page candidate=bundles.fetch();
            ui(()->{updating=false;refresh();
                if(current!=null&&current.sha.equals(candidate.sha)){if(pageReady)state("Interface já atualizada");else load(current);return;}
                if(!foreground){state("Atualização não aplicada; abra o Lab");return;}
                new AlertDialog.Builder(this).setTitle("Atualizar interface para "+candidate.version+"?")
                  .setMessage("Origem: pabloerlis/P7-SEF100-Android / main\nBlob: "+candidate.sha.substring(0,12)+"\nO código da interface pode enviar comandos ao Arduino após você autorizar a conexão. A versão anterior será mantida.")
                  .setNegativeButton("Cancelar",(d,w)->state("Atualização cancelada"))
                  .setPositiveButton("Baixar e aplicar",(d,w)->install(candidate)).show();
            });
        }catch(Exception e){ui(()->{updating=false;refresh();state("Falha na atualização: "+e.getMessage());});}});
    }
    private void install(LabBundle.Page p){
        if(connected||opening||requesting||closing||busy||updating||selecting||deferred!=null)return;
        updating=true;refresh();updates.execute(()->{try{bundles.install(p);ui(()->{updating=false;load(p);refresh();});}catch(Exception e){ui(()->{updating=false;state("Falha ao instalar: "+e.getMessage());refresh();});}});
    }
    private void recover(boolean factory){
        if(connected||opening||requesting||closing||busy||updating||selecting||deferred!=null)return;
        new AlertDialog.Builder(this).setTitle(factory?"Restaurar interface do APK?":"Restaurar interface anterior?")
          .setMessage("A comunicação USB permanece interrompida. Nenhum comando será enviado.")
          .setNegativeButton("Cancelar",null).setPositiveButton("Restaurar",(d,w)->{
            updating=true;refresh();updates.execute(()->{try{LabBundle.Page p=factory?bundles.factory():bundles.rollback();ui(()->{updating=false;load(p);refresh();});}catch(Exception e){ui(()->{updating=false;state("Falha na restauração: "+e.getMessage());refresh();});}});
          }).show();
    }
    private final class Bridge{
        @JavascriptInterface public void ready(){ui(()->{if(web!=null&&LOCAL_URL.equals(web.getUrl())){pageReady=true;state(connected?"USB conectado":"Interface pronta · USB desconectado");}});}
        @JavascriptInterface public void connect(int speed,String ending){ui(()->chooseNative(speed,ending));}
        @JavascriptInterface public void chooseUsb(){ui(()->chooseNative(0,""));}
        @JavascriptInterface public void copyLog(String text){ui(()->{if(!foreground||text==null||text.length()>150000)return;android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);clipboard.setPrimaryClip(ClipData.newPlainText("SEF100 Serial",text));});}
        @JavascriptInterface public void disconnect(){ui(()->LabActivity.this.disconnect("Desconectado; confira estado físico"));}
        @JavascriptInterface public void request(int id,String cmd,String prefix,int timeout,int quiet){ui(()->submit(id,cmd,prefix,timeout,quiet));}
    }
    private void notifyUsb(String message){
        trace(message);state(message);
        Toast.makeText(this,message,Toast.LENGTH_LONG).show();
    }
    private void endSelection(String message){
        selecting=false;refresh();state(message);
    }
    /** Enumeração nativa: mesma biblioteca e seleção por dispositivo do Diagnostic v0.3.0.
     *  A WebView não precisa estar pronta e o baud não impede a enumeração. */
    private void chooseNative(int suggestedBaud,String suggestedEnding){
        if(!foreground||connected||opening||requesting||closing||busy||updating||selecting||deferred!=null){
            notifyUsb("USB indisponível agora: conclua a operação atual ou desconecte");return;
        }
        try{
            attemptStarted=SystemClock.elapsedRealtime();trace("--- Nova tentativa: enumerando dispositivos ---");
            List<UsbSerialDriver> drivers=UsbSerialProber.getDefaultProber().findAllDrivers(usb);
            trace("Drivers seriais: "+drivers.size()+"; dispositivos USB: "+usb.getDeviceList().size());
            if(drivers.isEmpty()){
                int count=usb.getDeviceList().size();
                String message=count==0?"Nenhum dispositivo USB detectado":"USB detectado, mas sem driver serial reconhecido";
                state(message);
                StringBuilder details=new StringBuilder("Dispositivos USB detectados pelo Android: "+count);
                for(UsbDevice d:usb.getDeviceList().values()){
                    details.append(String.format(Locale.US,"\nVID:PID %04X:%04X · %s",d.getVendorId(),d.getProductId(),d.getDeviceName()));
                }
                details.append("\n\nConfira cabo de dados, OTG, alimentação e desconecte o aplicativo anterior.");
                new AlertDialog.Builder(this).setTitle(message).setMessage(details.toString()).setPositiveButton("OK",null).show();
                return;
            }
            String[] names=new String[drivers.size()];
            for(int n=0;n<drivers.size();n++){
                UsbDevice d=drivers.get(n).getDevice();
                names[n]=String.format(Locale.US,"%04X:%04X · %s",d.getVendorId(),d.getProductId(),d.getDeviceName());
            }
            selecting=true;refresh();state(drivers.size()+" interface(s) serial USB encontrada(s)");
            new AlertDialog.Builder(this).setTitle("Escolha o Arduino USB")
                .setItems(names,(dialog,index)->configureDevice(drivers.get(index).getDevice(),suggestedBaud,suggestedEnding))
                .setNegativeButton("Cancelar",(d,w)->endSelection("Seleção USB cancelada"))
                .setOnCancelListener(d->endSelection("Seleção USB cancelada")).show();
        }catch(Exception e){selecting=false;refresh();notifyUsb("Falha ao enumerar USB: "+e.getMessage());}
    }
    /** Configuração persistida na camada nativa, antes de solicitar permissão. */
    private void configureDevice(UsbDevice device,int suggestedBaud,String suggestedEnding){
        if(!foreground||!selecting){endSelection("Seleção interrompida");return;}
        LinearLayout fields=new LinearLayout(this);fields.setOrientation(LinearLayout.VERTICAL);fields.setPadding(dp(24),dp(12),dp(24),dp(8));
        TextView label=new TextView(this);label.setText("Baud rate do firmware (8N1)");fields.addView(label);
        EditText speed=new EditText(this);speed.setInputType(InputType.TYPE_CLASS_NUMBER);
        int saved=usbPrefs.getInt("baud",0);
        int initial=saved>=300&&saved<=2000000?saved:suggestedBaud>=300&&suggestedBaud<=2000000?suggestedBaud:0;
        speed.setHint("Informe o valor usado no Diagnostic");if(initial!=0)speed.setText(String.valueOf(initial));fields.addView(speed);
        TextView endLabel=new TextView(this);endLabel.setText("Terminador serial");fields.addView(endLabel);
        Spinner endings=new Spinner(this);String[] names={"LF","CRLF","CR"};
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,names);adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);endings.setAdapter(adapter);
        String previous=usbPrefs.getString("ending",Arrays.asList(names).contains(suggestedEnding)?suggestedEnding:"LF");
        endings.setSelection(Math.max(0,Arrays.asList(names).indexOf(previous)));fields.addView(endings);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Configuração USB serial").setView(fields)
          .setNegativeButton("Cancelar",(d,w)->endSelection("Conexão cancelada"))
          .setOnCancelListener(d->endSelection("Conexão cancelada")).setPositiveButton("Conectar",null).create();
        dialog.setOnShowListener(ignored->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                int value=Integer.parseInt(speed.getText().toString().trim());
                if(value<300||value>2000000)throw new NumberFormatException();
                String ending=(String)endings.getSelectedItem();
                if(!foreground||!selecting){dialog.dismiss();endSelection("Conexão interrompida");return;}
                baud=value;terminator=ending;suffix=ending.equals("CR")?"\r":ending.equals("CRLF")?"\r\n":"\n";
                usbPrefs.edit().putInt("baud",baud).putString("ending",terminator).apply();
                dialog.dismiss();selecting=false;beginDevice(device);
            }catch(NumberFormatException e){speed.setError("Informe baud de 300 a 2000000");}
            catch(Exception e){dialog.dismiss();selecting=false;refresh();notifyUsb("Falha na configuração: "+e.getMessage());}
        }));
        dialog.show();
    }
    private void beginDevice(UsbDevice selected){
        try{
            UsbDevice actual=null;
            for(UsbDevice d:usb.getDeviceList().values())if(d.getDeviceId()==selected.getDeviceId())actual=d;
            if(actual==null){refresh();notifyUsb("Dispositivo USB removido antes de conectar");return;}
            deviceId=actual.getDeviceId();
            trace(String.format(Locale.US,"Selecionado %04X:%04X · baud %d · %s",actual.getVendorId(),actual.getProductId(),baud,terminator));
            if(usb.hasPermission(actual)){trace("Permissão já concedida");permissionGranted(actual);return;}
            requesting=true;permissionDenied=false;permissionDeniedAt=0;permissionDeadline=SystemClock.elapsedRealtime()+60000;permissionGeneration++;trace("Solicitando permissão ao Android");refresh();state("Solicitando permissão USB");
            Intent intent=new Intent(permission()).setPackage(getPackageName()).putExtra("lab_permission_generation",permissionGeneration);
            int flags=PendingIntent.FLAG_UPDATE_CURRENT|(Build.VERSION.SDK_INT>=31?PendingIntent.FLAG_MUTABLE:0);
            usb.requestPermission(actual,PendingIntent.getBroadcast(this,permissionGeneration,intent,flags));
            main.removeCallbacks(permissionPoll);main.postDelayed(permissionPoll,150);
        }catch(Exception e){finishPermissionFailure("Permissão USB: "+e.getMessage());}
    }
    private UsbDevice findSelected(){
        for(UsbDevice d:usb.getDeviceList().values())if(d.getDeviceId()==deviceId)return d;
        return null;
    }
    // A concessão pode chegar antes de a Activity recuperar o foco, ou sem o callback esperado.
    // Consultar hasPermission não solicita nova permissão nem exige um segundo toque.
    private void checkPermission(){
        main.removeCallbacks(permissionPoll);
        if(!requesting||destroyed)return;
        UsbDevice d=findSelected();
        if(d==null){finishPermissionFailure("Dispositivo USB removido durante a permissão");return;}
        if(usb.hasPermission(d)){permissionGranted(d);return;}
        if(permissionDenied&&foreground&&resumed&&hasWindowFocus()&&SystemClock.elapsedRealtime()-permissionDeniedAt>=1000){finishPermissionFailure("Permissão USB não concedida");return;}
        if(SystemClock.elapsedRealtime()>=permissionDeadline){finishPermissionFailure("Tempo limite da autorização USB");return;}
        main.postDelayed(permissionPoll,150);
    }
    private void finishPermissionFailure(String message){
        main.removeCallbacks(permissionPoll);main.removeCallbacks(deferredOpen);
        requesting=false;deferred=null;deviceId=-1;refresh();notifyUsb(message);
    }
    private void permissionGranted(UsbDevice d){
        main.removeCallbacks(permissionPoll);requesting=false;permissionDenied=false;deferred=d;refresh();trace("Permissão confirmada por UsbManager");
        state("Permissão concedida · aguardando retorno ao Lab");
        scheduleDeferredOpen();
    }
    private void scheduleDeferredOpen(){
        main.removeCallbacks(deferredOpen);
        if(deferred!=null&&foreground&&resumed&&hasWindowFocus()&&!destroyed)
            main.postDelayed(deferredOpen,220);
    }
    private void openWhenReady(){
        if(deferred==null||!foreground||!resumed||!hasWindowFocus()||destroyed)return;
        UsbDevice d=findSelected();
        if(d==null||!usb.hasPermission(d)){finishPermissionFailure("Dispositivo ou autorização USB indisponível");return;}
        deferred=null;trace("Activity retomada; iniciando abertura");open(d);
    }
    private void open(UsbDevice d){
        opening=true;final int token=++generation;final int speed=baud;final String end=suffix;refresh();state("Abrindo USB…");trace("Abrindo porta USB");
        serial.execute(()->{try{
            closePort();
            UsbSerialDriver driver=UsbSerialProber.getDefaultProber().probeDevice(d);
            if(driver==null||driver.getPorts().isEmpty())throw new IOException("Driver indisponível");
            connection=usb.openDevice(d);if(connection==null)throw new IOException("Não foi possível abrir USB");
            port=driver.getPorts().get(0);port.open(connection);port.setParameters(speed,8,UsbSerialPort.STOPBITS_1,UsbSerialPort.PARITY_NONE);
            trace("Porta aberta; parâmetros 8N1 configurados");
            ui(()->{if(token==generation)state("USB aberta · aguardando resposta do Arduino");});
            // O tempo de boot é apenas uma janela inicial. A prontidão é confirmada pelo IN? real.
            // Nunca repetir OUT ou outro comando de escrita durante a inicialização.
            long bootEnd=SystemClock.elapsedRealtime()+2200;
            while(SystemClock.elapsedRealtime()<bootEnd){ensure(token);readStartup(30);}
            framer.reset();lines.clear();
            final String readyLine=UsbStartup.awaitReady(new UsbStartup.Link(){
                @Override public long now(){return SystemClock.elapsedRealtime();}
                @Override public void sendQuery()throws IOException{ensure(token);port.write(("IN?"+end).getBytes(StandardCharsets.US_ASCII),1000);}
                @Override public List<String> receive(int ms)throws IOException{ensure(token);return readStartup(ms);}
                @Override public void note(String message){trace(message);}
            },4,1500);
            // Descartar respostas tardias da sondagem, antes de liberar a fila normal.
            long quietUntil=SystemClock.elapsedRealtime()+100,limit=SystemClock.elapsedRealtime()+600;
            while(SystemClock.elapsedRealtime()<quietUntil){
                ensure(token);if(!readStartup(20).isEmpty()||framer.hasPartialLine())quietUntil=SystemClock.elapsedRealtime()+100;
                if(SystemClock.elapsedRealtime()>=limit)throw new IOException("RX não estabilizou após a inicialização");
            }
            ensure(token);trace("Firmware pronto: "+readyLine);
            ui(()->{if(token!=generation)return;opening=false;connected=true;state("USB conectado · "+speed+" baud · IN? confirmado");refresh();});
        }catch(Exception e){closePort();ui(()->{if(token!=generation)return;opening=false;connected=false;deviceId=-1;notifyUsb("Falha USB: "+e.getMessage());refresh();});}});
    }
    private List<String> readStartup(int ms)throws IOException{
        // Durante o boot podem chegar banners ou mensagens antigas. Registrar linhas completas
        // sem deixá-las entrar na fila de uma transação de operação.
        try{read(ms);}catch(IllegalStateException e){framer.reset();lines.clear();trace("RX inicial descartada: "+e.getMessage());return Collections.emptyList();}
        ArrayList<String> result=new ArrayList<>(lines);lines.clear();
        for(String line:result)trace("RX inicial: "+(line.length()>160?line.substring(0,160)+"…":line));
        return result;
    }
    private void closePort(){if(port!=null){try{port.close();}catch(Exception ignored){}port=null;}if(connection!=null){try{connection.close();}catch(Exception ignored){}connection=null;}framer.reset();lines.clear();}
    private void disconnect(String reason){
        if(closing)return;
        trace("Fechando USB: "+reason);
        ++generation;main.removeCallbacks(permissionPoll);main.removeCallbacks(deferredOpen);connected=false;opening=false;requesting=false;busy=false;deferred=null;deviceId=-1;closing=true;state(reason);refresh();
        serial.execute(()->{closePort();ui(()->{closing=false;refresh();state(reason);});});
    }
    private void reply(int id,boolean ok,String err,List<String> received){
        js("reply",obj("id",id,"ok",ok,"error",err==null?"":err,"lines",new JSONArray(received)));
    }
    private boolean valid(String s,int n,boolean empty){if(s==null||s.length()>n||(!empty&&s.isEmpty()))return false;for(int i=0;i<s.length();i++)if(s.charAt(i)<32||s.charAt(i)>126)return false;return true;}
    private void submit(int id,String cmd,String prefix,int timeout,int quiet){
        if(!pageReady||!foreground||!connected||busy||closing||updating){reply(id,false,"USB ocupado ou desconectado",Collections.emptyList());return;}
        if(!valid(cmd,512,false)||!valid(prefix,128,true)||timeout<50||timeout>60000||quiet<0||quiet>1000
          ||cmd.trim().startsWith("{")||cmd.trim().startsWith("[")||cmd.matches("(?i).*\\bRELE\\b.*")||cmd.matches("(?i).*\\bINA\\s+ALL\\b.*")||cmd.matches("(?i)\\s*MODE\\s*:\\s*JSON.*")){
            reply(id,false,"Comando TEXTO ou parâmetros inválidos",Collections.emptyList());return;
        }
        busy=true;refresh();int token=generation;String end=suffix;
        serial.execute(()->{
            ArrayList<String> received=new ArrayList<>();boolean ok=false,fatal=false;String error="";
            try{
                ensure(token);drain(token);
                port.write((cmd+end).getBytes(StandardCharsets.US_ASCII),1000);
                long deadline=SystemClock.elapsedRealtime()+timeout,last=0;boolean matched=false;
                while(SystemClock.elapsedRealtime()<deadline){
                    ensure(token);
                    read((int)Math.min(10,Math.max(1,deadline-SystemClock.elapsedRealtime())));
                    while(!lines.isEmpty()){
                        String line=lines.removeFirst();
                        if(received.size()>=256)throw new IOException("Resposta longa demais");
                        received.add(line);last=SystemClock.elapsedRealtime();
                        if(line.matches("(?i)^\\s*(ERROR|ERR)(?:\\b|:).*"))throw new Rejected(line);
                        if(prefix.isEmpty()||line.startsWith(prefix))matched=true;
                    }
                    if(matched&&!framer.hasPartialLine()&&(quiet==0||SystemClock.elapsedRealtime()-last>=quiet)){ok=true;break;}
                }
                if(!ok){error="Timeout ou resposta incompleta";fatal=true;}
            }catch(Rejected e){error=e.getMessage();}
             catch(Exception e){error=e.getMessage()==null?e.toString():e.getMessage();fatal=true;}
            if(fatal){trace("Falha de transação "+cmd+": "+error);closePort();}
            final boolean result=ok,drop=fatal;final String message=error;
            ui(()->{if(token!=generation)return;busy=false;reply(id,result,message,received);
                if(drop){connected=false;deviceId=-1;state("Falha após conexão USB: "+message+"; reconecte. Estado físico desconhecido.");}
                refresh();});
        });
    }
    private static final class Rejected extends Exception{Rejected(String s){super(s);}}
    private void ensure(int token)throws IOException{if(token!=generation||!foreground||port==null)throw new IOException("USB interrompido");}
    private void read(int ms)throws IOException{int n=port.read(rx,ms);if(n>0)framer.accept(rx,n,line->{if(lines.size()>=256)throw new IllegalStateException("Fila RX excedida");lines.add(line);});}
    private void drain(int token)throws IOException{
        // Descartar somente RX prévio sem misturar respostas de transações.
        // Uma leitura breve, sem a espera antiga de 250 ms.
        long limit=SystemClock.elapsedRealtime()+100;lines.clear();
        do{ensure(token);read(3);boolean empty=lines.isEmpty()&&!framer.hasPartialLine();lines.clear();if(empty)return;}while(SystemClock.elapsedRealtime()<limit);
        throw new IOException("RX não ficou silenciosa; sincronização incerta");
    }
    @Override protected void onStart(){super.onStart();foreground=true;}
    @Override protected void onResume(){super.onResume();resumed=true;if(requesting)checkPermission();scheduleDeferredOpen();}
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus){if(requesting)checkPermission();scheduleDeferredOpen();}else main.removeCallbacks(deferredOpen);}
    @Override protected void onPause(){resumed=false;main.removeCallbacks(deferredOpen);super.onPause();}
    @Override protected void onStop(){super.onStop();foreground=false;if(connected||opening)disconnect("Lab em segundo plano; USB interrompido");else if(requesting||deferred!=null)trace("Activity em segundo plano durante autorização");}
    @Override protected void onDestroy(){destroyed=true;foreground=false;++generation;main.removeCallbacks(permissionPoll);main.removeCallbacks(deferredOpen);unregisterReceiver(events);serial.execute(this::closePort);serial.shutdown();updates.shutdown();if(web!=null){web.removeJavascriptInterface("NativeLab");web.destroy();web=null;}super.onDestroy();}
}
