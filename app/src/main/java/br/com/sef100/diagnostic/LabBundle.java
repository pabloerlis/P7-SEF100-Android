package br.com.sef100.diagnostic;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;
import android.util.Base64;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.regex.*;
import javax.net.ssl.HttpsURLConnection;

/** O único recurso atualizável é um HTML autocontido do repositório autorizado. */
final class LabBundle {
    static final String URL="https://api.github.com/repos/pabloerlis/P7-SEF100-Android/contents/lab/index.html?ref=main";
    static final int MAX=512*1024;
    static final String MARKER="<meta name=\"sef100-lab-bridge\" content=\"1\">";
    static final Pattern VERSION=Pattern.compile("<meta name=\"sef100-lab-version\" content=\"([0-9]+\\.[0-9]+\\.[0-9]+(?:[-.][a-zA-Z0-9.-]{1,32})?)\">");
    final Context context; final SharedPreferences prefs;
    LabBundle(Context c){context=c;prefs=c.getSharedPreferences("lab-bundle",0);}
    static final class Page {
        final byte[] bytes;final String html,version,sha;
        Page(byte[] bytes)throws Exception{
            if(bytes.length<100||bytes.length>MAX)throw new IOException("Tamanho inválido do HTML");
            this.bytes=bytes;html=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            if(!html.contains(MARKER)||!html.trim().toLowerCase(Locale.ROOT).startsWith("<!doctype html>"))throw new IOException("Interface incompatível com a ponte v1");
            Matcher m=VERSION.matcher(html);if(!m.find())throw new IOException("Versão ausente ou inválida");version=m.group(1);
            MessageDigest digest=MessageDigest.getInstance("SHA-1");
            digest.update(("blob "+bytes.length+"\0").getBytes(StandardCharsets.US_ASCII));
            sha=hex(digest.digest(bytes));
        }
    }
    private static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.US,"%02x",x&255));return s.toString();}
    private static byte[] read(InputStream in,int limit)throws IOException{
        try(InputStream stream=in;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[8192];int n;while((n=stream.read(b))!=-1){if(out.size()+n>limit)throw new IOException("Limite de download excedido");out.write(b,0,n);}return out.toByteArray();
        }
    }
    private AtomicFile file(int slot){return new AtomicFile(new File(context.getFilesDir(),"lab-"+slot+".html"));}
    int active(){int x=prefs.getInt("active",-1);return x==0||x==1?x:-1;}
    Page bundled()throws Exception{return new Page(read(context.getAssets().open("index.html"),MAX));}
    Page load()throws Exception{int slot=active();if(slot<0)return bundled();try{return new Page(read(file(slot).openRead(),MAX));}catch(Exception e){select(-1);return bundled();}}
    private void select(int n)throws IOException{if(!prefs.edit().putInt("active",n).commit())throw new IOException("Falha ao salvar versão ativa");}
    Page fetch()throws Exception{
        HttpsURLConnection c=(HttpsURLConnection)new URL(URL).openConnection();
        c.setConnectTimeout(8000);c.setReadTimeout(12000);c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Accept","application/vnd.github+json");c.setRequestProperty("User-Agent","SEF100-Lab/1.0");
        try{
            int status=c.getResponseCode();if(status!=200)throw new IOException("GitHub HTTP "+status+" (verifique internet/limite de consultas)");
            JSONObject j=new JSONObject(new String(read(c.getInputStream(),MAX*3),StandardCharsets.UTF_8));
            if(!"file".equals(j.getString("type"))||!"lab/index.html".equals(j.getString("path"))||!"base64".equals(j.getString("encoding")))throw new IOException("Recurso inesperado");
            int size=j.getInt("size");if(size<100||size>MAX)throw new IOException("Tamanho informado inválido");
            byte[] data=Base64.decode(j.getString("content"),Base64.DEFAULT);
            Page page=new Page(data);
            if(data.length!=size||!page.sha.equals(j.getString("sha")))throw new IOException("Integridade do blob inválida");
            return page;
        }finally{c.disconnect();}
    }
    synchronized void install(Page page)throws Exception{
        int old=active(),next=old==0?1:0;AtomicFile f=file(next);FileOutputStream stream=f.startWrite();
        try{stream.write(page.bytes);f.finishWrite(stream);}catch(Exception e){f.failWrite(stream);throw e;}
        Page check=new Page(read(f.openRead(),MAX));if(!check.sha.equals(page.sha))throw new IOException("Falha de verificação local");
        if(!prefs.edit().putInt("previous",old).putInt("active",next).commit())throw new IOException("Falha ao ativar atualização");
    }
    synchronized Page rollback()throws Exception{
        int prev=prefs.getInt("previous",-1),old=active();
        if(prev!=0&&prev!=1)prev=-1;
        Page page=prev==-1?bundled():new Page(read(file(prev).openRead(),MAX));
        if(!prefs.edit().putInt("active",prev).putInt("previous",old).commit())throw new IOException("Falha ao restaurar");
        return page;
    }
    synchronized Page factory()throws Exception{Page p=bundled();if(!prefs.edit().putInt("previous",active()).putInt("active",-1).commit())throw new IOException("Falha ao restaurar");return p;}
}
