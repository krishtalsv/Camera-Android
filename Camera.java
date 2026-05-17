package com.skw;

import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;

import android.hardware.camera2.CameraCaptureSession;
//import android.hardware.camera2.CaptureRequest.Builder;
import android.hardware.camera2.CaptureRequest;

import android.view.Surface;

import android.media.ImageReader;
import android.media.Image;
import android.graphics.ImageFormat;

import android.app.Activity;
import android.os.Handler;
import android.os.HandlerThread;

import android.content.Context;
import java.util.Arrays;

import java.nio.ByteBuffer;

import android.graphics.Rect;

/*
// CAM2 //
// USAGE
 camera cam = new camera();

 cam.open( camid, width, height, zoom, activity );
 // example: cam.open( "0", 1200, 1600, 2.0, .. );

 // handler camera cadrs
 while( ... )
  synchronized(cam.loc)
   {
    try { 
       cam.loc.wait(); 
       } catch (Exception e){ ... }

    // hanler pixels cam.rgb[]
    // example
    int i = 0;
    for( int y; y<cam.h; y++) 
     for( x=0; x<cam.w; x++, i++ )
      {
        int pixel_xy_rgb = cam.rgb[i];
        ...
      }
   }
} // end while
*/
  

public class Camera
 implements ImageReader.OnImageAvailableListener
{  
 String id;
 Object loc = new Object();
 // output 
 int rgb[];
 int w; int h;
 double zoom;

 CameraDevice dev;
 int sw, sh; //sensor dimensions

 // output image 
 int cw,ch;// camera real image !! may be rotated 
 int rotate; // angle to rotate

 HandlerThread backgroundThread;
 Handler backgroundHandler; 

CameraCaptureSession captureSession;
 
 ImageReader imageReader; 

//
void open( String _id, int _w, int _h, double _zoom, Activity a)
{    
id=_id;
w=_w; h=_h; zoom=_zoom;

log.s( "cam open req size "+w+"x"+h );
//if (true) return; 

CameraManager manager=(CameraManager)a.getSystemService(Context.CAMERA_SERVICE);     

// Choose the sizes for camera preview and video recording
try{ 

CameraCharacteristics ch = manager.getCameraCharacteristics(id);

 rotate = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
  
 log.s(String.format("need rotate sensor image: %d",rotate));

//CameraCharacteristics ch = manager.getCameraCharacteristics(id);
 Rect rc= ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
 sw=rc.right; sh=rc.bottom;
//Float maxZoom = ch.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
log.sf("sensor size:%dx%d", rc.right,rc.bottom);

 backgroundThread = new HandlerThread("CameraBackground");
 backgroundThread.start();
 backgroundHandler = new Handler(backgroundThread.getLooper());

  //capture handler
 imageReader = ImageReader.newInstance( h, w, ImageFormat.YUV_420_888, 1);
 imageReader.setOnImageAvailableListener( this, backgroundHandler);

 manager.openCamera( id, stateCallback, backgroundHandler); 

 } catch(Exception e){ log.s(e); }

}


CameraDevice.StateCallback stateCallback = 
new CameraDevice.StateCallback() 
{
@Override
public void onOpened(CameraDevice camera) 
{
 log.s("cam2 onOpened:" +camera);
 dev = camera;

  //output surfaces
 Surface surfaces[] = new Surface[1];
 surfaces[0] = imageReader.getSurface();

 try{
  //create session
  camera.createCaptureSession(
   Arrays.asList(surfaces),
   captureSessionStateCallback, 
   backgroundHandler //null
   );
   
 } catch (CameraAccessException e) { log.s(e); }

 }

 @Override
 public void onDisconnected(CameraDevice camera) 
 {//происходит при передаче камеры напр. другому приложению
  log.s("cam2 onDisconnected");
  close(); 
 }

 @Override
 public void onError(CameraDevice camera, int error) 
 {  
  log.s("cam2 onError error:"+error);
  close(); 
 }
           
}; //camera statecallback

CameraCaptureSession.StateCallback captureSessionStateCallback = new CameraCaptureSession.StateCallback()
 {
  @Override
  public void onConfigured(CameraCaptureSession session)
  {
   captureSession = session;
    
   //set request
   try{
      //prepare request
   CaptureRequest.Builder b = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);

   b.addTarget(imageReader.getSurface()); 
   b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
 //zoom
 int cropw = (int)(sw/zoom); int croph=(int)(sh/zoom);
 int x0= (sw-cropw)/2; int y0= (sh-croph)/2;
 Rect rc = new Rect( x0, y0, x0+cropw, y0+croph); 
 // If zooming while recording or taking a photo, you must apply the same zoom region to the still capture builder!
 b.set(CaptureRequest.SCALER_CROP_REGION, rc );

   captureSession.setRepeatingRequest( b.build(), null, backgroundHandler );
  // session.setRepeatingRequest(builder.build(),CaptureCallback,backgroundHandler);
   } catch (CameraAccessException e) { log.s(e); }
  } 
  @Override
  public void onConfigureFailed(CameraCaptureSession session){ }
};

void close() 
{
  try {
  if( captureSession!=null){ captureSession.close(); captureSession = null;  }
  if( dev !=null) { dev.close(); dev = null; }
  //stop imageReader
  if( backgroundThread!=null)
  {
  backgroundThread.quitSafely();
  try {
    backgroundThread.join();
    backgroundThread = null;
    backgroundHandler = null;
    } catch (InterruptedException e) { log.s(e); }   
  }
  if( imageReader!=null ) { imageReader.close(); imageReader = null; }
  } catch (Exception e) {  log.s(e); }

}

/////////
long t0; long dt; long dtyuv;
YUV yuv = new YUV();
boolean pause;

// ImageReader onImageAvailableListener 
 @Override
 public void onImageAvailable(ImageReader reader) {
  if( pause )  return; 
 //get last image and convert to RGB
 Image image = reader.acquireLatestImage(); if (image == null) return;
 cw = image.getWidth(); ch = image.getHeight();

 synchronized(loc)
 {
  long t=System.currentTimeMillis();
  
  int n = cw*ch;
  if(rgb == null || rgb.length!=n) rgb=new int[n];
  yuv.getPixels( image, rgb, w, h, rotate );
  long t1 = dtyuv=System.currentTimeMillis();
  dtyuv=t1-t;
  dt = t1-t0;
  t0=t1;
  loc.notify();
 }

 sb.s("cadr/sec:"+((1000/dt)+(1000%dt)/dt/2) +" dtcadr:"+ dt + " dtYUV:"+dtyuv+
    " open size" +w +"x"+h +
    " camera size" +cw +"x"+ch);
 
 image.close();
 }
             
}//camera class

class Capture{
 }

class YUV
{
byte[] Y,U,V;
//accelerator
static final int[] rv=new int[256],  gu=new int[256], gv=new int[256],bu=new int[256];

static
{
 final double krv=1.402, kgv=0.71414,kgu=0.34414,kbu=1.772;
//final double krv=1.596, kgv=0.813, kgu=0.391,kbu=2.018;
 for(int i=0;i<256;i++)
 {
  int v = i-128;
  rv[i] = (int)(krv*v);
  gv[i] = (int)(kgv*v); 
  gu[i] = (int)(kgu*v); 
  bu[i] = (int)(kbu*v);
 }
}
int k=0;
void getPixels(final Image image, final int rgb[], int w, int h, final int rotate ) {

final Image.Plane planes[] = image.getPlanes();

final ByteBuffer bY=planes[0].getBuffer();
final ByteBuffer bU=planes[1].getBuffer();
final ByteBuffer bV=planes[2].getBuffer();

 int cbrow = planes[0].getRowStride();//row stride for this plane, in bytes.
 int cbY= bY.remaining(); //
 int _h = cbY/cbrow;
 int cbUV =bU.remaining();

if(Y == null || Y.length< cbrow) 
{
 Y=new byte[cbrow]; U=new byte[cbrow];V=new byte[cbrow]; 
 log.s("YUV size"+cbrow+"."+_h + " len" + cbY);
}
//if(true) return;

int kg=0, kb=0, kr=0;
int i = 0;

for(int y=0; cbY>0; y++)
{
 int cb=(cbY>cbrow)?cbrow:cbY;
 bY.get(Y,0,cb); //get gray line
 cbY-=cb;
 if((y&1)==0)
 {//get color line
  cb=(cbUV>cbrow)?cbrow:cbUV;
  bU.get(U,0,cb); bV.get(V,0,cb);
  cbUV-=cb; 
 }

 if(rotate == 90) 

//result[x][h - 1 - y] = matrix[y][x];
{
if(y>=w)break;
i=(w-(y)-1); 
}
else
// Формула для 270 градусов по часовой (или 90 против)
// rotated[w - 1 - x][y] = matrix[y][x];
if(rotate == 270) 
{
if(y>=w)break;
i=w*h - (y)-1; 
}

final int di = (rotate == 90)?w:(rotate == 270)?-w:1;

 for(int x=0; x<cb; x++, i+=di) 
 {
 
 final int Y1 = Y[x]&0xff; 

 // color
 if((x&1)==0)
 {
  final int u = (U[x]&0xff);//-128;
  final int v = (V[x]&0xff);//-128;
  kr=rv[v];kg=gu[u]+gv[v];kb=bu[u];
 }
       
 // This is the integer variant to convert YCbCr to RGB, NTSC values.
 // found at https://software.intel.com/en-us/android/articles/trusted-tools-in-the-new-android-world-optimization-techniques-from-intel-sse-intrinsics-to  

 // Y -= 16; U -= 128; V -= 128;
 // R = 1.164 * Y + 1.596 * V;
 // G = 1.164 * Y - 0.392 * U - 0.813 * V;
 // B = 1.164 * Y + 2.017 * U;

 int r = Y1+kr; if(r<0)r=0; else if(r>255)r=255;
 int g = Y1-kg; if(g<0)g=0; else if(g>255)g=255;
 int b = Y1+kb; if(b<0)b=0; else if(b>255)b=255;
 if(i<rgb.length && i>=0) 
 rgb[i]=(r<<16)|(g<<8)|b;

 }  
 }
 }
}


