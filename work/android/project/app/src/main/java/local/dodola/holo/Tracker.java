package local.dodola.holo;

import android.app.Activity;
import android.graphics.*;
import android.hardware.Camera;
import android.media.FaceDetector;
import android.os.*;
import java.util.*;

@SuppressWarnings("deprecation")
final class Tracker {
    interface Listener {void status(String text);void face(double x,double y,long start);}
    final Activity activity;final SurfaceTexture surface;final Listener listener;
    final HandlerThread thread=new HandlerThread("head-tracking");Handler handler;
    volatile boolean closed;Camera camera;int rotation,sw,sh,dw,dh;
    int[] grayPixels;Bitmap bitmap;FaceDetector detector;
    long lastProcessed, lastHardware;final FaceDetector.Face[] faces=new FaceDetector.Face[3];
    Tracker(Activity a,SurfaceTexture s,Listener l){activity=a;surface=s;listener=l;}
    void start(){thread.start();handler=new Handler(thread.getLooper());handler.post(this::open);}
    private void open(){
        if(closed)return;
        try{
            Camera.CameraInfo info=new Camera.CameraInfo();int id=-1;
            for(int i=0;i<Camera.getNumberOfCameras();i++){Camera.getCameraInfo(i,info);if(info.facing==Camera.CameraInfo.CAMERA_FACING_FRONT){id=i;break;}}
            if(id<0){listener.status("未发现前置相机，可拖动预览");return;}
            int display=activity.getWindowManager().getDefaultDisplay().getRotation()*90;
            rotation=(info.orientation+display)%360;
            camera=Camera.open(id);Camera.Parameters p=camera.getParameters();Camera.Size best=null;double score=Double.MAX_VALUE;
            for(Camera.Size sz:p.getSupportedPreviewSizes()){
                double delta=Math.abs(sz.width*sz.height-640*480)+80000*Math.abs((double)sz.width/sz.height-4./3);
                if(delta<score){score=delta;best=sz;}
            }
            sw=best.width;sh=best.height;p.setPreviewSize(sw,sh);p.setPreviewFormat(ImageFormat.NV21);camera.setParameters(p);
            int rw=(rotation%180==0?sw:sh),rh=(rotation%180==0?sh:sw);
            float ratio=Math.min(1f,320f/Math.max(rw,rh));dw=Math.max(2,Math.round(rw*ratio)/2*2);dh=Math.max(2,Math.round(rh*ratio));
            grayPixels=new int[dw*dh];bitmap=Bitmap.createBitmap(dw,dh,Bitmap.Config.RGB_565);detector=new FaceDetector(dw,dh,3);
            camera.setPreviewTexture(surface);
            camera.setPreviewCallbackWithBuffer((bytes,cam)->{
                if(closed||bytes==null)return;
                try{detect(bytes);}catch(RuntimeException ignored){}finally{if(!closed)cam.addCallbackBuffer(bytes);}
            });
            for(int i=0;i<3;i++)camera.addCallbackBuffer(new byte[sw*sh*3/2]);
            boolean hw=p.getMaxNumDetectedFaces()>0;
            if(hw)camera.setFaceDetectionListener((list,cam)->{
                Camera.Face chosen=null;
                for(Camera.Face face:list)if(face.score>=45&&(chosen==null||face.rect.width()>chosen.rect.width()))chosen=face;
                if(chosen==null||closed)return;
                lastHardware=SystemClock.elapsedRealtime();
                float x=chosen.rect.exactCenterX()/1000f,y=chosen.rect.exactCenterY()/1000f;
                float u=x,v=y;if(rotation==90){u=-y;v=x;}else if(rotation==180){u=-x;v=-y;}else if(rotation==270){u=y;v=-x;}
                listener.face(-u,-v,System.currentTimeMillis());
            });
            camera.startPreview();
            if(hw){try{camera.startFaceDetection();}catch(RuntimeException ignored){}}
            listener.status("前置相机已开启");
        }catch(Exception e){releaseCamera();listener.status("前置相机不可用，可拖动预览");android.util.Log.w("HoloTracker","camera",e);}
    }
    private void detect(byte[] frame){
        long now=SystemClock.elapsedRealtime();if(now-lastProcessed<100||now-lastHardware<600)return;lastProcessed=now;
        long start=System.currentTimeMillis();
        int rw=rotation%180==0?sw:sh,rh=rotation%180==0?sh:sw;
        for(int j=0;j<dh;j++){int v=Math.min(rh-1,(int)((j+.5)*rh/dh));
            for(int i=0;i<dw;i++){int u=Math.min(rw-1,(int)((i+.5)*rw/dw)),sx=u,sy=v;
                if(rotation==90){sx=v;sy=sh-1-u;}else if(rotation==180){sx=sw-1-u;sy=sh-1-v;}else if(rotation==270){sx=sw-1-v;sy=u;}
                int l=frame[sy*sw+sx]&255;grayPixels[j*dw+i]=0xff000000|l<<16|l<<8|l;
            }
        }
        bitmap.setPixels(grayPixels,0,dw,0,0,dw,dh);int n=detector.findFaces(bitmap,faces);
        FaceDetector.Face f=null;for(int i=0;i<n;i++)if(faces[i].confidence()>=.4f&&(f==null||faces[i].eyesDistance()>f.eyesDistance()))f=faces[i];
        if(f!=null){PointF eye=new PointF();f.getMidPoint(eye);listener.face(1-2*eye.x/dw,1-2*(eye.y+.3*f.eyesDistance())/dh,start);}
    }
    void close(){closed=true;if(handler!=null)handler.post(()->{releaseCamera();thread.quitSafely();});}
    private void releaseCamera(){if(camera!=null){try{camera.setPreviewCallbackWithBuffer(null);camera.stopPreview();}catch(RuntimeException ignored){}camera.release();camera=null;}if(bitmap!=null){bitmap.recycle();bitmap=null;}}
}
