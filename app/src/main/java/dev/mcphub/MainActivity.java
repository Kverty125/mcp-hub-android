package dev.mcphub;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.Color;
import android.widget.*;
import org.json.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    LinearLayout root;
    JSONArray entries;
    boolean scripts;
    int editing=-1;
    EditText name, value;
    Spinner provider;
    final java.util.ArrayList<Runnable> probes=new java.util.ArrayList<>();
    final java.util.concurrent.ExecutorService network=java.util.concurrent.Executors.newFixedThreadPool(3);
    @Override protected void onResume(){super.onResume();for(Runnable probe:new java.util.ArrayList<>(probes))probe.run();}
    @Override protected void onDestroy(){network.shutdownNow();super.onDestroy();}
    void openApp(String pkg){
        Intent launch=getPackageManager().getLaunchIntentForPackage(pkg);
        if(launch==null){message("Приложение не найдено: "+pkg);return;}
        try{startActivity(launch);}catch(Exception e){message("Не удалось открыть приложение.");}
    }
    void termuxScript(boolean start){
        String action=start?"start":"stop";
        String path="/data/data/com.termux/files/home/.mcp-hub/"+action+".sh";
        new AlertDialog.Builder(this).setTitle("Termux: "+action)
          .setMessage("Выполнить локальный скрипт "+path+"? Только заранее созданный вами файл. Запуск выполняется в Termux.")
          .setNegativeButton("Отмена",null).setPositiveButton("Запустить",(d,w)->{
              if(checkSelfPermission("com.termux.permission.RUN_COMMAND")!=android.content.pm.PackageManager.PERMISSION_GRANTED){
                  requestPermissions(new String[]{"com.termux.permission.RUN_COMMAND"},42);
                  return;
              }
              Intent cmd=new Intent("com.termux.RUN_COMMAND");
              cmd.setClassName("com.termux","com.termux.app.RunCommandService");
              cmd.putExtra("com.termux.RUN_COMMAND_PATH",path);
              cmd.putExtra("com.termux.RUN_COMMAND_WORKDIR","/data/data/com.termux/files/home");
              cmd.putExtra("com.termux.RUN_COMMAND_BACKGROUND",false);
              cmd.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION","0");
              try{if(startService(cmd)==null)throw new IllegalStateException();
                  message("Запрос передан Termux. Проверьте его вывод и статус MCP.");
              }catch(Exception e){message("Не удалось передать запрос. Проверьте установку Termux и разрешение внешних приложений.");}
          }).show();
    }
    TextView statusLabel(){TextView t=new TextView(this);t.setTextSize(14);t.setText("Статус: не проверен");root.addView(t);return t;}
    void addPreset(String n,String url,int type){
        name.setText(n);value.setText(url);provider.setSelection(type);editing=-1;
    }
    @Override public void onCreate(Bundle b) { super.onCreate(b); show(false); }
    String key(){return scripts?"scripts":"servers";}
    void show(boolean mode){
        scripts=mode; editing=-1; probes.clear();
        try { entries=new JSONArray(getPreferences(0).getString(key(),"[]")); } catch(Exception e){entries=new JSONArray();}
        ScrollView scroll=new ScrollView(this); root=new LinearLayout(this);root.setOrientation(1);
        root.setPadding(24,48,24,32);scroll.addView(root);setContentView(scroll);
        label("MCP HUB  /  0.2.0",24);
        button("MCP-серверы",()->show(false));button("Скрипты",()->show(true));
        label(scripts?"Локальный каталог скриптов":"Профили Streamable HTTP",19);
        name=field("Название",false);value=field(scripts?"Текст скрипта":"https://server.example/mcp",scripts);
        if(!scripts){
            provider=new Spinner(this);
            ArrayAdapter<String> kinds=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Другой MCP","MT Manager","Termux"});
            provider.setAdapter(kinds);root.addView(provider);
            button("Шаблон MT Manager",()->addPreset("MT Manager","http://127.0.0.1:8787/mcp",1));
            button("Шаблон Termux",()->addPreset("Termux","http://127.0.0.1:8000/mcp",2));
        }
        button("Сохранить профиль",()->save());
        button("Отмена редактирования",()->show(scripts));
        for(int i=0;i<entries.length();i++){
            JSONObject row=entries.optJSONObject(i);if(row==null)continue;
            final int index=i; final String n=row.optString("name"),v=row.optString("value");
            label(n,18);
            label(scripts?"Сохранённый текст":v,14);
            final int kind=row.optInt("provider",0);
            if(!scripts){
                TextView status=statusLabel();
                Runnable probe=()->check(v,status);
                probes.add(probe);
                button("Обновить статус",probe);
                if(kind==1){
                    button("Открыть MT Manager",()->openApp("bin.mt.plus"));
                    label("MCP: меню → Инструменты → MCP Service → Start/Stop",14);
                }else if(kind==2){
                    button("Открыть Termux",()->openApp("com.termux"));
                    button("Запустить локальный MCP",()->termuxScript(true));
                    button("Остановить локальный MCP",()->termuxScript(false));
                }
                probe.run();
            }
            button("Редактировать",()->{editing=index;name.setText(n);value.setText(v);if(!scripts)provider.setSelection(Math.min(2,Math.max(0,kind)));});
            
            button("Удалить",()->new AlertDialog.Builder(this).setMessage("Удалить "+n+"?").setNegativeButton("Нет",null).setPositiveButton("Да",(d,w)->{entries.remove(index);persist();show(scripts);}).show());
        }
    }
    void label(String s,int size){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setPadding(0,12,0,8);root.addView(t);}
    EditText field(String hint,boolean multi){EditText t=new EditText(this);t.setHint(hint);t.setSingleLine(!multi);if(multi)t.setMinLines(4);root.addView(t);return t;}
    void button(String s,Runnable r){Button b=new Button(this);b.setText(s);b.setOnClickListener(v->r.run());root.addView(b);}
    void persist(){getPreferences(0).edit().putString(key(),entries.toString()).apply();}
    static URL validate(String raw)throws Exception{
        URL u=new URL(raw);String host=u.getHost();
        if(host.isEmpty()||u.getUserInfo()!=null||u.getRef()!=null)throw new Exception("Недопустимый URL");
        if(!u.getProtocol().equals("https")&&!(u.getProtocol().equals("http")&&(host.equals("localhost")||host.equals("127.0.0.1"))))throw new Exception("Требуется HTTPS или localhost");
        return u;
    }
    void save(){
        try{
            String n=name.getText().toString().trim(),v=value.getText().toString().trim();
            if(n.isEmpty()||v.isEmpty())throw new Exception("Заполните поля");
            if(!scripts)validate(v);
            JSONObject o=new JSONObject();o.put("name",n);o.put("value",v);if(!scripts)o.put("provider",provider.getSelectedItemPosition());
            if(editing<0)entries.put(o);else entries.put(editing,o);
            persist();show(scripts);
        }catch(Exception e){message(e.getMessage());}
    }
    void message(String s){new AlertDialog.Builder(this).setMessage(s).setPositiveButton("OK",null).show();}
    void check(String raw,TextView statusView){
        statusView.setText("Статус: проверяется…");
        network.execute(()->{
            HttpURLConnection c=null;
            String output;
            try{
                c=(HttpURLConnection)validate(raw).openConnection();
                c.setInstanceFollowRedirects(false);c.setConnectTimeout(8000);c.setReadTimeout(8000);
                c.setRequestMethod("POST");c.setDoOutput(true);
                c.setRequestProperty("Content-Type","application/json");
                c.setRequestProperty("Accept","application/json, text/event-stream");
                String body="{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-03-26\",\"capabilities\":{},\"clientInfo\":{\"name\":\"MCP Hub\",\"version\":\"0.2.0\"}}}";
                try(OutputStream os=c.getOutputStream()){os.write(body.getBytes(StandardCharsets.UTF_8));}
                int status=c.getResponseCode();
                output="Статус: HTTP "+status;
                if(status==200){
                    try(BufferedReader reader=new BufferedReader(new InputStreamReader(c.getInputStream(),StandardCharsets.UTF_8))){
                        for(int i=0;i<32;i++){
                            String line=reader.readLine();if(line==null)break;
                            if(line.startsWith("data:"))line=line.substring(5).trim();
                            if(!line.startsWith("{"))continue;
                            JSONObject obj=new JSONObject(line);
                            if(obj.optInt("id",-1)==1&&obj.optJSONObject("result")!=null){
                                output+=" · MCP initialize OK\n"+obj.getJSONObject("result").optString("protocolVersion");break;
                            }
                            output+=" · ответ без результата initialize";break;
                        }
                    }
                }
            }catch(Exception e){output="Статус: сервер недоступен ("+e.getClass().getSimpleName()+")";}
            finally{if(c!=null)c.disconnect();}
            final String result=output;runOnUiThread(()->{if(!isFinishing())statusView.setText(result);});
        });
    }
}
