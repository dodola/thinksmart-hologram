package com.prismpod.filament;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.Size;
import android.view.Surface;

import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.facedetector.FaceDetector;

import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.function.IntSupplier;

final class FaceTrackingController {
    private static final String TAG = "PrismPodFace";
    private static final String MODEL = "face/blaze_face_short_range.tflite";
    private static final long FRAME_INTERVAL_MS = 100;
    private static final long LOST_FACE_MS = 450;

    interface Listener {
        void onFace(float x, float y, float width);
        void onStatus(String status);
    }

    private record CameraInput(String id, int sensorOrientation, Size size) {}

    private final Context context;
    private final CameraManager cameras;
    private final CameraInput input;
    private final IntSupplier screenRotation;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean foreground;
    private boolean enabled;
    private Capture capture;

    FaceTrackingController(Context context, IntSupplier screenRotation, Listener listener) {
        this.context = context.getApplicationContext();
        this.screenRotation = screenRotation;
        this.listener = listener;
        cameras = context.getSystemService(CameraManager.class);
        input = findInput(cameras);
    }

    boolean isAvailable() {
        return input != null;
    }

    void setEnabled(boolean enabled) {
        this.enabled = enabled && isAvailable();
        if (!enabled) listener.onStatus("off");
        reconcile();
    }

    void setForeground(boolean foreground) {
        this.foreground = foreground;
        reconcile();
    }

    private void reconcile() {
        if (!enabled || !foreground) {
            if (capture != null) capture.stop();
            return;
        }
        if (capture == null) {
            listener.onStatus("starting");
            capture = new Capture();
            capture.start();
        }
    }

    private void publishStatus(Capture source, String status) {
        main.post(() -> {
            if (capture == source && enabled && foreground && !source.stopping) listener.onStatus(status);
        });
    }

    private void publishFace(Capture source, float x, float y, float width) {
        main.post(() -> {
            if (capture == source && enabled && foreground && !source.stopping) listener.onFace(x, y, width);
        });
    }

    private void captureClosed(Capture source, String problem) {
        main.post(() -> {
            if (capture != source) return;
            capture = null;
            if (problem != null && !source.stopping) {
                enabled = false;
                if (foreground) listener.onStatus(problem);
            }
            reconcile();
        });
    }

    private static CameraInput findInput(CameraManager manager) {
        if (manager == null) return null;
        try {
            for (String id : manager.getCameraIdList()) {
                CameraCharacteristics details = manager.getCameraCharacteristics(id);
                if (!Integer.valueOf(CameraCharacteristics.LENS_FACING_FRONT).equals(
                        details.get(CameraCharacteristics.LENS_FACING))) continue;
                StreamConfigurationMap map = details.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                Size[] sizes = map == null ? null : map.getOutputSizes(ImageFormat.YUV_420_888);
                Size selected = chooseSize(sizes);
                Integer orientation = details.get(CameraCharacteristics.SENSOR_ORIENTATION);
                if (selected != null) return new CameraInput(id, orientation == null ? 0 : orientation, selected);
            }
        } catch (CameraAccessException | IllegalArgumentException exception) {
            Log.w(TAG, "Could not query a front camera.", exception);
        }
        return null;
    }

    private static Size chooseSize(Size[] sizes) {
        if (sizes == null) return null;
        Size result = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (Size size : sizes) {
            int longEdge = Math.max(size.getWidth(), size.getHeight());
            int shortEdge = Math.min(size.getWidth(), size.getHeight());
            // Choose a modest camera stream for detection on older display hardware.
            if (shortEdge < 144 || longEdge > 1280) continue;
            double distance = Math.abs(Math.log((double) longEdge * shortEdge / (384 * 288)))
                    + 0.5 * Math.abs((double) longEdge / shortEdge - 4.0 / 3);
            if (distance < bestDistance) {
                bestDistance = distance;
                result = size;
            }
        }
        return result;
    }

    private final class Capture {
        private final HandlerThread thread = new HandlerThread("PrismPodFace");
        private final FrameConverter converter = new FrameConverter();
        private Handler worker;
        private volatile boolean stopping;
        private boolean opening;
        private boolean closed;
        private String problem;
        private CameraDevice camera;
        private CameraCaptureSession session;
        private ImageReader reader;
        private FaceDetector detector;
        private long lastFrameMs;
        private long lastFaceMs;
        private boolean finding = true;

        void start() {
            thread.start();
            worker = new Handler(thread.getLooper());
            worker.post(this::open);
        }

        void stop() {
            if (stopping) return;
            stopping = true;
            worker.post(this::close);
        }

        @SuppressLint("MissingPermission")
        private void open() {
            if (stopping) {
                close();
                return;
            }
            if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                fail("denied", null);
                return;
            }
            try {
                var options = FaceDetector.FaceDetectorOptions.builder()
                        .setBaseOptions(BaseOptions.builder().setModelAssetPath(MODEL).build())
                        .setRunningMode(RunningMode.VIDEO)
                        .setMinDetectionConfidence(0.55f)
                        .build();
                detector = FaceDetector.createFromOptions(context, options);
                if (stopping) {
                    close();
                    return;
                }
                reader = ImageReader.newInstance(input.size().getWidth(), input.size().getHeight(),
                        ImageFormat.YUV_420_888, 3);
                reader.setOnImageAvailableListener(this::readFrame, worker);
                opening = true;
                cameras.openCamera(input.id(), cameraState, worker);
            } catch (SecurityException exception) {
                opening = false;
                fail("denied", null);
            } catch (CameraAccessException | RuntimeException | LinkageError exception) {
                opening = false;
                fail("error", exception);
            }
        }

        private final CameraDevice.StateCallback cameraState = new CameraDevice.StateCallback() {
            @Override
            public void onOpened(CameraDevice device) {
                opening = false;
                camera = device;
                if (stopping) close();
                else beginCapture(device);
            }

            @Override
            public void onDisconnected(CameraDevice device) {
                opening = false;
                device.close();
                fail("error", null);
            }

            @Override
            public void onError(CameraDevice device, int error) {
                opening = false;
                device.close();
                Log.w(TAG, "Front camera reported error " + error);
                fail("error", null);
            }
        };

        @SuppressWarnings("deprecation")
        private void beginCapture(CameraDevice device) {
            Surface surface = reader.getSurface();
            try {
                CaptureRequest.Builder request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                request.addTarget(surface);
                device.createCaptureSession(Collections.singletonList(surface), new CameraCaptureSession.StateCallback() {
                    @Override
                    public void onConfigured(CameraCaptureSession configured) {
                        if (stopping || closed) {
                            configured.close();
                            return;
                        }
                        session = configured;
                        try {
                            session.setRepeatingRequest(request.build(), null, worker);
                            publishStatus(Capture.this, "finding");
                        } catch (CameraAccessException | RuntimeException exception) {
                            fail("error", exception);
                        }
                    }

                    @Override
                    public void onConfigureFailed(CameraCaptureSession failed) {
                        failed.close();
                        fail("error", null);
                    }
                }, worker);
            } catch (CameraAccessException | RuntimeException exception) {
                fail("error", exception);
            }
        }

        private void readFrame(ImageReader source) {
            if (stopping || closed) return;
            try (Image frame = source.acquireLatestImage()) {
                long now = SystemClock.elapsedRealtime();
                if (frame == null || now - lastFrameMs < FRAME_INTERVAL_MS) return;
                lastFrameMs = now;
                Bitmap bitmap = converter.convert(frame, clockwiseRotation());
                try (MPImage image = new BitmapImageBuilder(bitmap).build()) {
                    RectF face = largestFace(image, now);
                    if (face == null) {
                        if (!finding && now - lastFaceMs >= LOST_FACE_MS) {
                            finding = true;
                            publishStatus(this, "finding");
                        }
                        return;
                    }
                    lastFaceMs = now;
                    if (finding) {
                        finding = false;
                        publishStatus(this, "tracking");
                    }
                    // Mirror the upright front camera like a selfie preview.
                    publishFace(this, clamp(1f - face.centerX() / image.getWidth()),
                            clamp(face.centerY() / image.getHeight()), clamp(face.width() / image.getWidth()));
                }
            } catch (RuntimeException exception) {
                fail("error", exception);
            }
        }

        private RectF largestFace(MPImage image, long timestamp) {
            RectF largest = null;
            float area = 0;
            for (var detection : detector.detectForVideo(image, timestamp).detections()) {
                RectF candidate = detection.boundingBox();
                if (!Float.isFinite(candidate.left) || !Float.isFinite(candidate.top)
                        || !Float.isFinite(candidate.right) || !Float.isFinite(candidate.bottom)) continue;
                RectF visible = new RectF(candidate);
                if (!visible.intersect(0, 0, image.getWidth(), image.getHeight())) continue;
                float size = visible.width() * visible.height();
                if (size > area) {
                    largest = visible;
                    area = size;
                }
            }
            return largest;
        }

        private int clockwiseRotation() {
            int degrees = switch (screenRotation.getAsInt()) {
                case Surface.ROTATION_90 -> 90;
                case Surface.ROTATION_180 -> 180;
                case Surface.ROTATION_270 -> 270;
                default -> 0;
            };
            // Android's front-camera relative rotation is counterclockwise.
            return (degrees - input.sensorOrientation() + 360) % 360;
        }

        private void fail(String status, Throwable exception) {
            if (exception != null) Log.w(TAG, "Face tracking stopped.", exception);
            problem = status;
            close();
        }

        private void close() {
            if (closed) return;
            if (session != null) {
                session.close();
                session = null;
            }
            if (camera != null) {
                camera.close();
                camera = null;
            }
            if (reader != null) {
                reader.close();
                reader = null;
            }
            if (detector != null) {
                detector.close();
                detector = null;
            }
            // Wait for the pending open callback so its CameraDevice can be closed.
            if (opening) return;
            closed = true;
            thread.quitSafely();
            captureClosed(this, problem);
        }
    }

    private static float clamp(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    private static final class FrameConverter {
        private int[] pixels = new int[0];

        Bitmap convert(Image image, int rotation) {
            Rect crop = image.getCropRect();
            int width = crop.width();
            int height = crop.height();
            boolean quarterTurn = rotation == 90 || rotation == 270;
            int outputWidth = quarterTurn ? height : width;
            int outputHeight = quarterTurn ? width : height;
            if (pixels.length < width * height) pixels = new int[width * height];

            Image.Plane[] planes = image.getPlanes();
            ByteBuffer y = planes[0].getBuffer();
            ByteBuffer u = planes[1].getBuffer();
            ByteBuffer v = planes[2].getBuffer();
            int yStep = planes[0].getPixelStride();
            int uStep = planes[1].getPixelStride();
            int vStep = planes[2].getPixelStride();
            int step = switch (rotation) {
                case 90 -> outputWidth;
                case 180 -> -1;
                case 270 -> -outputWidth;
                default -> 1;
            };
            for (int row = 0; row < height; row++) {
                int sourceRow = crop.top + row;
                int yRow = y.position() + sourceRow * planes[0].getRowStride();
                int uRow = u.position() + (sourceRow / 2) * planes[1].getRowStride();
                int vRow = v.position() + (sourceRow / 2) * planes[2].getRowStride();
                int destination = switch (rotation) {
                    case 90 -> height - 1 - row;
                    case 180 -> (height - 1 - row) * outputWidth + width - 1;
                    case 270 -> (width - 1) * outputWidth + row;
                    default -> row * outputWidth;
                };
                for (int column = crop.left; column < crop.right; column++, destination += step) {
                    int luminance = Math.max(0, (y.get(yRow + column * yStep) & 255) - 16);
                    int blueChroma = (u.get(uRow + (column / 2) * uStep) & 255) - 128;
                    int redChroma = (v.get(vRow + (column / 2) * vStep) & 255) - 128;
                    int red = rgb((298 * luminance + 409 * redChroma + 128) >> 8);
                    int green = rgb((298 * luminance - 100 * blueChroma - 208 * redChroma + 128) >> 8);
                    int blue = rgb((298 * luminance + 516 * blueChroma + 128) >> 8);
                    pixels[destination] = 0xff000000 | red << 16 | green << 8 | blue;
                }
            }
            return Bitmap.createBitmap(pixels, outputWidth, outputHeight, Bitmap.Config.ARGB_8888);
        }

        private static int rgb(int value) {
            return Math.min(255, Math.max(0, value));
        }
    }
}
