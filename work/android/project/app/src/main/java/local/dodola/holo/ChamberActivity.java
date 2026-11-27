package local.dodola.holo;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.SurfaceTexture;
import android.os.Bundle;
import android.view.*;
import android.webkit.*;
import android.widget.FrameLayout;
import org.json.JSONObject;
import java.io.*;
import java.util.Locale;

public final class ChamberActivity extends Activity implements TextureView.SurfaceTextureListener {
    private WebView web;
    private TextureView preview;
    private Tracker tracker;
    private boolean active;
    private String cameraState="等待相机";
    private static final String HOST="appassets.androidplatform.net";
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(5894);
        FrameLayout root=new FrameLayout(this);setContentView(root);
        preview=new TextureView(this);root.addView(preview,new FrameLayout.LayoutParams(4,4));
        preview.setSurfaceTextureListener(this);
        web=new WebView(this);root.addView(web,new FrameLayout.LayoutParams(-1,-1));
        web.setBackgroundColor(0xff101d2b);web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.getSettings().setJavaScriptEnabled(true);web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);web.getSettings().setCacheMode(WebSettings.LOAD_NO_CACHE);
        web.setWebChromeClient(new WebChromeClient(){
            @Override public boolean onConsoleMessage(ConsoleMessage msg){android.util.Log.d("HoloViewer",msg.message());return true;}
        });
        web.setWebViewClient(new WebViewClient(){
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest req){
                String path=req.getUrl().getPath();
                if(!"https".equals(req.getUrl().getScheme())||!HOST.equals(req.getUrl().getHost())||path==null||!path.matches("/[A-Za-z0-9_.-]+")||path.contains(".."))return new WebResourceResponse("text/plain","UTF-8",null);
                String f=path.substring(1);
                String mime=f.endsWith(".html")?"text/html":f.endsWith(".js")?"application/javascript":"model/gltf-binary";
                try{return new WebResourceResponse(mime,mime.startsWith("model")?null:"UTF-8",getAssets().open(f));}
                catch(IOException ex){return new WebResourceResponse("text/plain","UTF-8",null);}
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req){return true;}
            @Override public void onPageFinished(WebView view,String url){notifyStatus(cameraState);}
        });
        web.addJavascriptInterface(new Bridge(),"Chamber");web.loadUrl("https://"+HOST+"/index.html");
    }
    final class Bridge {
        @JavascriptInterface public void enableCamera(){runOnUiThread(()->{
            if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.CAMERA},1);
            else startTracking();
        });}
        @JavascriptInterface public String status(){return cameraState;}
    }
    private void notifyStatus(String text){
        cameraState=text;if(web!=null)web.evaluateJavascript("window.cameraStatus && window.cameraStatus("+JSONObject.quote(text)+")",null);
    }
    private void startTracking(){
        if(!active||tracker!=null||!preview.isAvailable())return;
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){notifyStatus("相机未授权，可拖动预览");return;}
        Tracker t=new Tracker(this,preview.getSurfaceTexture(),new Tracker.Listener(){
            @Override public void status(String text){runOnUiThread(()->{if(active)notifyStatus(text);});}
            @Override public void face(double x,double y,long start){runOnUiThread(()->{
                if(active&&web!=null)web.evaluateJavascript(String.format(Locale.US,"window.headSample && window.headSample(%.5f,%.5f,%.0f)",x,y,(double)start),null);
            });}
        });
        tracker=t;t.start();
    }
    private void releaseTracker(){if(tracker!=null){tracker.close();tracker=null;}}
    @Override protected void onResume(){super.onResume();active=true;if(web!=null)web.onResume();startTracking();}
    @Override protected void onPause(){active=false;releaseTracker();if(web!=null)web.onPause();super.onPause();}
    @Override protected void onDestroy(){releaseTracker();if(web!=null){web.removeJavascriptInterface("Chamber");web.destroy();web=null;}super.onDestroy();}
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] grants){super.onRequestPermissionsResult(code,p,grants);startTracking();}
    @Override public void onSurfaceTextureAvailable(SurfaceTexture st,int w,int h){startTracking();}
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st){releaseTracker();return true;}
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st,int w,int h){}
    @Override public void onSurfaceTextureUpdated(SurfaceTexture st){}
}
