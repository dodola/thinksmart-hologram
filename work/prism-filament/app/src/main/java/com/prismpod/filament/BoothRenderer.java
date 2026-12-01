package com.prismpod.filament;

import android.app.ActivityManager;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;
import android.opengl.Matrix;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Choreographer;
import android.view.Surface;
import android.view.SurfaceView;

import com.google.android.filament.Box;
import com.google.android.filament.Camera;
import com.google.android.filament.ColorGrading;
import com.google.android.filament.Engine;
import com.google.android.filament.EntityManager;
import com.google.android.filament.Filament;
import com.google.android.filament.IndirectLight;
import com.google.android.filament.LightManager;
import com.google.android.filament.MaterialInstance;
import com.google.android.filament.RenderableManager;
import com.google.android.filament.Renderer;
import com.google.android.filament.Scene;
import com.google.android.filament.SwapChain;
import com.google.android.filament.ToneMapper;
import com.google.android.filament.TransformManager;
import com.google.android.filament.View;
import com.google.android.filament.Viewport;
import com.google.android.filament.android.DisplayHelper;
import com.google.android.filament.android.UiHelper;
import com.google.android.filament.gltfio.Animator;
import com.google.android.filament.gltfio.AssetLoader;
import com.google.android.filament.gltfio.FilamentAsset;
import com.google.android.filament.gltfio.Gltfio;
import com.google.android.filament.gltfio.ResourceLoader;
import com.google.android.filament.gltfio.UbershaderProvider;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Owns the Filament engine and swap chain on the Activity's main thread. */
public final class BoothRenderer {
    private static final String TAG = "PrismFilament";
    private static final int MAX_MODEL_BYTES = 48 * 1024 * 1024;
    private static final int MAX_MOTION_BYTES = 16 * 1024 * 1024;
    private static final long FRAME_REPORT_INTERVAL = 6_000_000_000L;
    private static final float FIGURE_HEIGHT = 2.4f;
    private static final float FIELD_OF_VIEW = 32f;
    private static final double FIELD_TANGENT = Math.tan(Math.toRadians(FIELD_OF_VIEW * 0.5));

    private static final float[] ROOM_IRRADIANCE = {
        .93559f, .92981f, .91543f,
        .15344f, .15893f, .16267f,
        -.03804f, -.04408f, -.05314f,
        -.10488f, -.11210f, -.12446f,
        0f, 0f, 0f,
        0f, 0f, 0f,
        -.02993f, -.02304f, -.01204f,
        0f, 0f, 0f,
        -.08337f, -.07379f, -.05359f
    };

    public interface Listener {
        void onModelReady(String name);
        void onModelError(String message);
        default void onModelLoading(boolean loading) {}
        default void onMotionChanged(String name) {}
        default void onMotionError(String message) {}
        default void onPostureChanged(StandingIdle.Role posture) {}
        default void onFuiFrame(FuiProjection.Frame frame) {}
    }

    @FunctionalInterface
    private interface ModelInput {
        ByteBuffer read() throws IOException;
    }

    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService preparation = Executors.newSingleThreadExecutor();
    private final Choreographer choreographer;
    private final Choreographer.FrameCallback frameCallback = this::renderFrame;
    private final EntityManager entities;
    private final Engine engine;
    private final Renderer renderer;
    private final View view;
    private final Scene scene;
    private final Camera camera;
    private final DisplayHelper displayHelper;
    private final UiHelper uiHelper;
    private final UbershaderProvider materials;
    private final AssetLoader assetLoader;
    private final ResourceLoader resourceLoader;
    private final IndirectLight indirectLight;
    private final int cameraEntity;
    private final int keyLight;
    private final int scanLight;
    private final FilamentAsset projectionAsset;
    private final FuiProjection projection;
    private final boolean budgetDevice;
    private final long frameIntervalNanos;
    private final Renderer.FrameInfo[] recentFrames = createFrameHistory();
    private final float[] scanTransform = new float[16];
    private final float[] contactTransform = new float[16];
    private final float[] footWorld = new float[16];
    private final float[] headWorld = new float[16];
    private final float[] shadowTransform = new float[16];
    private final float[] ledgeTransform = new float[16];

    private FilamentAsset room;
    private FilamentAsset projectedShadow;
    private FilamentAsset contactOcclusion;
    private FootContact leftContact;
    private FootContact rightContact;
    private int visibleRoom;
    private FilamentAsset scanner;
    private FilamentAsset ledge;
    private ClothDynamics.Surface ledgeSurface;
    private boolean ledgeVisible;
    private FilamentAsset currentModel;
    private FilamentAsset pendingModel;
    private Animator currentAnimator;
    private Animator pendingAnimator;
    private VrmAsset.Prepared pendingMetadata;
    private AvatarMotion motion;
    private AvatarCloth cloth;
    private AvatarFace avatarFace;
    private int headEntity;
    private int hipsEntity;
    private VrmaMotion.Rig currentRig;
    private List<StandingIdle.Clip> standingIdleClips = Collections.emptyList();
    private Map<StandingIdle.Role, List<StandingIdle.Clip>> companionClips = Collections.emptyMap();
    private StandingIdle standingIdle;
    private AvatarHitZones hitZones;
    private VrmaMotion importedMotion;
    private VrmaMotion.Bound boundMotion;
    private final MusicDance musicDance = new MusicDance();
    private ColorGrading fxaaColors;
    private Future<?> preparationTask;
    private Future<?> motionTask;
    private SwapChain swapChain;
    private boolean running;
    private boolean destroyed;
    private boolean reducedMotion;
    private boolean antialias;
    private boolean ambientOcclusion = true;
    private boolean calibration;
    private boolean scannerVisible;
    private boolean observerPresent;
    private StandingIdle.Role reportedPosture;
    private float scanProgress;
    private float animationTime;
    private int modelRequest;
    private int motionRequest;
    private int width = 1;
    private int height = 1;
    private float wantedYaw;
    private float wantedPitch;
    private float yaw;
    private float pitch;
    private float figureWidth = 1.1f;
    private float figureDepth = .6f;
    private float observerYaw;
    private float observerPitch;
    private float restFraming;
    private float controlInset;
    private float insetFraming;
    private float speakingMouth;
    private long lastFrameNanos;
    private long lastSubmittedNanos;
    private long reportStartNanos;
    private long reportBeginNanos;
    private long reportPoseNanos;
    private long reportClothNanos;
    private int reportClothContacts;
    private long reportSubmitNanos;
    private int reportCallbacks;
    private int reportAttempts;
    private int reportSubmitted;

    public BoothRenderer(Context context, SurfaceView surface, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        choreographer = Choreographer.getInstance();
        Filament.init();
        Gltfio.init();
        engine = Engine.create(Engine.Backend.OPENGL);
        entities = EntityManager.get();
        renderer = engine.createRenderer();
        view = engine.createView();
        scene = engine.createScene();
        cameraEntity = entities.create();
        camera = engine.createCamera(cameraEntity);
        displayHelper = new DisplayHelper(context);
        materials = new UbershaderProvider(engine);
        assetLoader = new AssetLoader(engine, materials, entities);
        resourceLoader = new ResourceLoader(engine, true);

        ActivityManager manager = context.getSystemService(ActivityManager.class);
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        if (manager != null) manager.getMemoryInfo(memory);
        budgetDevice = manager == null || manager.isLowRamDevice() || memory.totalMem < 3L * 1024 * 1024 * 1024;
        frameIntervalNanos = budgetDevice ? 32_750_000L : 16_000_000L;

        Renderer.ClearOptions clear = new Renderer.ClearOptions();
        clear.clear = true;
        clear.clearColor = new double[] {.91, .91, .90, 1};
        renderer.setClearOptions(clear);
        camera.setExposure(16f, 1f / 125f, 100f);
        view.setCamera(camera);
        view.setScene(scene);
        applyRenderProfile();
        if (budgetDevice) {
            View.RenderQuality quality = new View.RenderQuality();
            quality.hdrColorBuffer = View.QualityLevel.LOW;
            view.setRenderQuality(quality);
            view.setScreenSpaceRefractionEnabled(false);
        }

        updateScreenOcclusion();

        indirectLight = new IndirectLight.Builder()
                .irradiance(3, ROOM_IRRADIANCE).intensity(31000f).build(engine);
        scene.setIndirectLight(indirectLight);

        LightManager.ShadowOptions shadows = new LightManager.ShadowOptions();
        shadows.mapSize = budgetDevice ? 256 : 512;
        shadows.shadowFar = 12f;
        shadows.screenSpaceContactShadows = !budgetDevice;
        shadows.stepCount = 8;
        shadows.maxShadowDistance = .38f;
        keyLight = entities.create();
        new LightManager.Builder(LightManager.Type.DIRECTIONAL)
                .color(1f, .994f, .984f).intensity(61000f)
                .direction(-.40f, -.83f, -.41f)
                .castShadows(!budgetDevice).shadowOptions(shadows).build(engine, keyLight);
        scanLight = entities.create();
        new LightManager.Builder(LightManager.Type.POINT)
                .color(.13f, .83f, 1f).position(0f, .3f, .45f)
                .falloff(1.1f).intensity(0f).build(engine, scanLight);
        scene.addEntity(keyLight);

        loadRoom();
        if (budgetDevice) {
            loadProjectedShadow();
            loadContactOcclusion();
        }
        scanner = loadWorldAsset("world/scanner.glb", false);
        ledge = loadWorldAsset("world/ledge.glb", false);
        projectionAsset = loadWorldAsset("world/projection.glb", false);
        projection = new FuiProjection(engine, scene, projectionAsset);
        updateProjection();
        updateCamera(0);
        uiHelper = new UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK);
        uiHelper.setRenderCallback(new UiHelper.RendererCallback() {
            @Override
            public void onNativeWindowChanged(Surface nativeSurface) {
                releaseSwapChain();
                if (destroyed) return;
                swapChain = engine.createSwapChain(nativeSurface, uiHelper.getSwapChainFlags());
                if (surface.getDisplay() != null) displayHelper.attach(renderer, surface.getDisplay());
            }

            @Override
            public void onDetachedFromSurface() {
                releaseSwapChain();
            }

            @Override
            public void onResized(int newWidth, int newHeight) {
                if (destroyed || (newWidth == width && newHeight == height)) return;
                width = Math.max(1, newWidth);
                height = Math.max(1, newHeight);
                view.setViewport(new Viewport(0, 0, width, height));
                updateProjection();
                engine.flushAndWait();
                Log.i(TAG, "GLES surface " + width + "x" + height + " budget=" + budgetDevice);
            }
        });
        uiHelper.attachTo(surface);
        preparation.execute(() -> {
            List<StandingIdle.Clip> clips = StandingIdle.load(this::readBundled);
            Map<StandingIdle.Role, List<StandingIdle.Clip>> actions = StandingIdle.loadActions(this::readBundled);
            List<MusicDance.Clip> musicClips = MusicDance.load(this::readBundled);
            main.post(() -> {
                if (destroyed) return;
                standingIdleClips = clips;
                companionClips = actions;
                musicDance.setLibrary(musicClips);
            });
        });
    }

    public void loadBuiltIn(String assetPath) {
        requestModel(() -> readBundled(assetPath));
    }

    public void loadModel(Uri uri) {
        requestModel(() -> {
            try (InputStream source = context.getContentResolver().openInputStream(uri)) {
                if (source == null) throw new IOException("模型文件无法打开。");
                return readStream(source);
            }
        });
    }

    public void loadMotion(Uri uri) {
        requestMotion(() -> {
            try (InputStream source = context.getContentResolver().openInputStream(uri)) {
                if (source == null) throw new IOException("动作文件无法打开。");
                return readStream(source, MAX_MOTION_BYTES, "动作文件超过 16 MB。");
            }
        });
    }

    void loadBundledMotion(String path) {
        requestMotion(() -> readBundled(path));
    }

    private void requestMotion(ModelInput source) {
        if (destroyed) return;
        int request = ++motionRequest;
        if (motionTask != null) motionTask.cancel(true);
        motionTask = preparation.submit(() -> {
            try {
                VrmaMotion clip = VrmaMotion.parse(source.read());
                main.post(() -> activateMotion(request, clip));
            } catch (IOException | RuntimeException error) {
                main.post(() -> reportMotionError(request, error));
            }
        });
    }

    void syncMusic(BoothMusic.Beat beat) {
        if (!destroyed) musicDance.sync(beat);
    }

    private void activateMotion(int request, VrmaMotion clip) {
        if (destroyed || request != motionRequest) return;
        try {
            if (currentRig == null) throw new IOException("请先载入一个带人体骨骼的 VRM 角色。");
            VrmaMotion.Bound next = currentRig.bind(clip);
            if (avatarFace != null) avatarFace.clear();
            musicDance.releasePose();
            if (boundMotion != null) boundMotion.restore();
            else if (standingIdle != null) standingIdle.releasePose();
            importedMotion = clip;
            boundMotion = next;
            animationTime = 0f;
            reportPosture();
            Log.i(TAG, "Native motion ready: " + clip.name());
            listener.onMotionChanged(clip.name());
        } catch (IOException | RuntimeException error) {
            reportMotionError(request, error);
        }
    }

    public void clearMotion() {
        if (destroyed) return;
        motionRequest++;
        if (motionTask != null) motionTask.cancel(true);
        if (avatarFace != null) avatarFace.restoreAnimatedEyes();
        if (boundMotion != null) {
            boundMotion.restore();
            updateContacts();
        }
        boundMotion = null;
        importedMotion = null;
        animationTime = 0f;
        listener.onMotionChanged(null);
    }

    private void reportMotionError(int request, Throwable error) {
        if (destroyed || request != motionRequest) return;
        Log.w(TAG, "Could not load VRMA motion", error);
        String message = error instanceof IOException ? error.getMessage() : null;
        listener.onMotionError(message == null || message.isBlank() ? "无法打开这个 VRMA 动作。" : message);
    }

    boolean touchAvatar(float horizontal, float vertical) {
        if (destroyed || hitZones == null || horizontal < 0f || horizontal > 1f
                || vertical < 0f || vertical > 1f) {
            return false;
        }
        return reactToTouch(hitZones.hit(camera, width, height, horizontal * width, vertical * height));
    }

    boolean reactToTouch(StandingIdle.Role region) {
        boolean reacted = region != null && running && !destroyed && !reducedMotion
                && boundMotion == null && !musicDance.active(reducedMotion)
                && standingIdle != null && standingIdle.react(region);
        if (reacted) reportPosture();
        return reacted;
    }

    boolean canPose(StandingIdle.Role posture) {
        return !reducedMotion && boundMotion == null && !musicDance.active(false)
                && standingIdle != null && standingIdle.canPose(posture)
                && (posture != StandingIdle.Role.SEAT || (ledge != null && hipsEntity != 0));
    }

    boolean setPosture(StandingIdle.Role posture) {
        if (standingIdle == null || (posture != null && !canPose(posture))) return false;
        if (!standingIdle.selectPosture(posture)) return false;
        reportPosture();
        return true;
    }

    void setObserverPresent(boolean present) {
        observerPresent = present;
        if (!present) {
            observerYaw = 0f;
            observerPitch = 0f;
        }
        if (standingIdle != null) standingIdle.setObserving(present);
        reportPosture();
    }

    void setObserver(float horizontal, float vertical) {
        observerYaw = Float.isFinite(horizontal) ? horizontal : 0f;
        observerPitch = Float.isFinite(vertical) ? vertical : 0f;
    }

    void setControlInset(float fraction) {
        controlInset = Math.max(0f, Math.min(.44f, fraction));
    }

    void setFuiState(boolean available, boolean open, boolean orbit) {
        projection.setState(available, open, orbit);
    }

    void setFuiLens(float heading, boolean tapped) {
        projection.aim(heading, tapped);
    }

    void setFuiOrigin(float x, float y) {
        projection.position(x, y);
    }

    void setSpeakingMouth(float strength) {
        speakingMouth = Math.max(0f, Math.min(1f, strength));
    }

    private void reportPosture() {
        StandingIdle.Role posture = standingIdle == null ? null : standingIdle.selectedPosture();
        if (posture == reportedPosture) return;
        reportedPosture = posture;
        listener.onPostureChanged(posture);
    }

    public void setView(float yawDegrees, float pitchDegrees) {
        if (Float.isFinite(yawDegrees)) wantedYaw = (yawDegrees % 360f + 360f) % 360f;
        if (Float.isFinite(pitchDegrees)) wantedPitch = Math.max(-20f, Math.min(65f, pitchDegrees));
    }

    public void setCalibration(boolean enabled) {
        calibration = enabled;
        if (standingIdle != null) standingIdle.setBooth(!enabled);
        reportPosture();
        updateScanner();
    }

    public void setScanProgress(float progress) {
        scanProgress = Float.isFinite(progress) ? Math.max(0f, Math.min(1f, progress)) : 0f;
        updateScanner();
    }

    public void setAntialias(boolean enabled) {
        if (antialias == enabled) return;
        antialias = enabled;
        if (!destroyed) applyRenderProfile();
    }

    private void applyRenderProfile() {
        if (budgetDevice && antialias && fxaaColors == null) {
            // Keep the prelit booth colors consistent when FXAA enables Filament's post-processing.
            fxaaColors = new ColorGrading.Builder().toneMapper(new ToneMapper.Linear()).build(engine);
            view.setColorGrading(fxaaColors);
        }
        view.setPostProcessingEnabled(!budgetDevice || antialias);
        view.setShadowingEnabled(!budgetDevice);
        view.setAntiAliasing(antialias ? View.AntiAliasing.FXAA : View.AntiAliasing.NONE);
    }

    public void setAmbientOcclusion(boolean enabled) {
        if (destroyed || ambientOcclusion == enabled) return;
        ambientOcclusion = enabled;
        updateScreenOcclusion();
        updateRoomVisibility();
        updateContacts();
    }

    private void updateScreenOcclusion() {
        View.AmbientOcclusionOptions options = new View.AmbientOcclusionOptions();
        options.enabled = ambientOcclusion && !budgetDevice;
        options.radius = .24f;
        options.intensity = .82f;
        options.resolution = .5f;
        options.quality = View.QualityLevel.LOW;
        view.setAmbientOcclusionOptions(options);
    }

    public void setReducedMotion(boolean reduced) {
        reducedMotion = reduced;
        if (motion != null) motion.setReducedMotion(reduced);
    }

    public void resume() {
        if (running || destroyed) return;
        running = true;
        lastFrameNanos = 0L;
        lastSubmittedNanos = 0L;
        resetFrameReport(0L);
        choreographer.postFrameCallback(frameCallback);
    }

    public void pause() {
        running = false;
        lastFrameNanos = 0L;
        lastSubmittedNanos = 0L;
        choreographer.removeFrameCallback(frameCallback);
    }

    public void destroy() {
        if (destroyed) return;
        destroyed = true;
        pause();
        modelRequest++;
        motionRequest++;
        preparation.shutdownNow();
        uiHelper.detach();
        releaseSwapChain();
        cancelPendingModel();
        removeAsset(currentModel);
        removeAsset(projectedShadow);
        removeAsset(contactOcclusion);
        removeAsset(scanner);
        removeAsset(ledge);
        removeAsset(projectionAsset);
        removeAsset(room);
        scene.setIndirectLight(null);
        engine.destroyIndirectLight(indirectLight);
        destroyLight(scanLight);
        destroyLight(keyLight);
        engine.destroyView(view);
        if (fxaaColors != null) engine.destroyColorGrading(fxaaColors);
        engine.destroyScene(scene);
        engine.destroyRenderer(renderer);
        engine.destroyCameraComponent(cameraEntity);
        entities.destroy(cameraEntity);
        resourceLoader.destroy();
        assetLoader.destroy();
        materials.destroyMaterials();
        materials.destroy();
        engine.destroy();
    }

    private void requestModel(ModelInput input) {
        if (destroyed) return;
        final int ticket = ++modelRequest;
        if (preparationTask != null) preparationTask.cancel(true);
        cancelPendingModel();
        listener.onModelLoading(true);
        preparationTask = preparation.submit(() -> {
            try {
                VrmAsset.Prepared prepared = VrmAsset.prepare(input.read(), budgetDevice, budgetDevice);
                main.post(() -> beginModelLoad(ticket, prepared));
            } catch (IOException | RuntimeException error) {
                main.post(() -> reportModelError(ticket, error));
            }
        });
    }

    private void beginModelLoad(int ticket, VrmAsset.Prepared prepared) {
        if (ticket != modelRequest || destroyed) return;
        try {
            pendingModel = assetLoader.createAsset(prepared.glb());
            if (pendingModel == null) throw new IOException("Filament 无法读取这个 VRM。");
            if (!resourceLoader.asyncBeginLoad(pendingModel)) {
                throw new IOException("模型材质无法加载。");
            }
            pendingAnimator = pendingModel.getInstance().getAnimator();
            pendingMetadata = prepared;
        } catch (IOException | RuntimeException error) {
            cancelPendingModel();
            reportModelError(ticket, error);
        }
    }

    private void finishModelLoad() {
        if (pendingMetadata == null) return;
        try {
            resourceLoader.asyncUpdateLoad();
            if (resourceLoader.asyncGetLoadProgress() < 1f) return;

            float[] size = normalize(pendingModel);
            TransformManager transforms = engine.getTransformManager();
            VrmaMotion.Rig incomingRig = VrmaMotion.captureRig(transforms, pendingModel, pendingMetadata.humanoid());
            VrmaMotion.Bound incomingBound = null;
            String retargetError = null;
            if (importedMotion != null && incomingRig != null) {
                try {
                    incomingBound = incomingRig.bind(importedMotion);
                } catch (IOException error) {
                    retargetError = error.getMessage();
                }
            }
            FootPose leftFoot = footPose(leftContact, pendingModel, pendingMetadata.humanoid().get("leftFoot"));
            FootPose rightFoot = footPose(rightContact, pendingModel, pendingMetadata.humanoid().get("rightFoot"));
            setShadows(pendingModel, !budgetDevice, !budgetDevice);
            AvatarCloth incomingCloth = new AvatarCloth(transforms, pendingModel, pendingMetadata.humanoid(),
                    pendingMetadata.cloth(), FIGURE_HEIGHT);
            AvatarMotion incomingMotion = new AvatarMotion(transforms, pendingModel, pendingMetadata.humanoid());
            incomingMotion.setReducedMotion(reducedMotion);
            boolean hasAuthoredMotion = pendingAnimator.getAnimationCount() > 0;
            StandingIdle incomingIdle = hasAuthoredMotion || pendingMetadata.humanoid().isEmpty() ? null
                    : StandingIdle.bind(standingIdleClips, companionClips, incomingRig);
            if (incomingIdle != null) {
                incomingIdle.setBooth(!calibration);
                incomingIdle.setObserving(observerPresent);
            }
            AvatarFace incomingFace = hasAuthoredMotion ? null : new AvatarFace(transforms,
                    engine.getRenderableManager(), pendingModel, pendingMetadata.humanoid(), pendingMetadata.expressions());
            String headName = pendingMetadata.humanoid().get("head");
            int incomingHead = headName == null ? 0 : pendingModel.getFirstEntityByName(headName);
            String hipsName = pendingMetadata.humanoid().get("hips");
            int incomingHips = hipsName == null ? 0 : pendingModel.getFirstEntityByName(hipsName);
            AvatarHitZones incomingHitZones = incomingIdle == null ? null :
                    new AvatarHitZones(transforms, pendingModel, pendingMetadata.humanoid(), FIGURE_HEIGHT);
            if (incomingBound != null) incomingBound.apply(0f);
            else if (hasAuthoredMotion) pendingAnimator.applyAnimation(0, 0f);
            else if (incomingIdle != null) incomingIdle.apply(0f);
            else incomingMotion.update(0f);
            pendingAnimator.updateBoneMatrices();
            alignProjectedShadow(pendingModel, pendingMetadata);
            pendingModel.releaseSourceData();

            if (currentModel == null && projectedShadow != null) scene.addEntities(projectedShadow.getEntities());
            removeAsset(currentModel);
            currentModel = pendingModel;
            currentAnimator = pendingAnimator;
            motion = incomingMotion;
            cloth = incomingCloth;
            avatarFace = incomingFace;
            headEntity = incomingHead;
            hipsEntity = incomingHips;
            currentRig = incomingRig;
            standingIdle = incomingIdle;
            hitZones = incomingHitZones;
            boundMotion = incomingBound;
            musicDance.setRig(incomingRig);
            animationTime = 0f;
            figureWidth = size[0];
            figureDepth = size[1];
            scene.addEntities(currentModel.getEntities());
            bindContact(leftContact, leftFoot);
            bindContact(rightContact, rightFoot);
            updateContacts();
            updateLedge();
            reportPosture();

            String name = pendingMetadata.name();
            pendingModel = null;
            pendingAnimator = null;
            pendingMetadata = null;
            Log.i(TAG, "Native model ready: " + name);
            Log.i(TAG, "Cloth rig: " + incomingCloth.boneCount() + " links");
            if (avatarFace != null) Log.i(TAG, "Native face ready: eyes=" + avatarFace.eyeCount()
                    + ", morphs=" + avatarFace.expressionCount());
            listener.onModelLoading(false);
            listener.onModelReady(name);
            if (importedMotion != null) {
                if (boundMotion != null) listener.onMotionChanged(importedMotion.name());
                else {
                    importedMotion = null;
                    listener.onMotionChanged(null);
                    listener.onMotionError(retargetError == null ? "当前角色无法绑定这个动作。" : retargetError);
                }
            }
        } catch (IOException | RuntimeException error) {
            cancelPendingModel();
            reportModelError(modelRequest, error);
        }
    }

    private void reportModelError(int ticket, Throwable error) {
        if (ticket != modelRequest || destroyed) return;
        Log.e(TAG, "Could not load native model", error);
        listener.onModelLoading(false);
        String message = error instanceof IOException ? error.getMessage() : null;
        listener.onModelError(message == null || message.isEmpty() ? "这个 VRM 模型无法打开。" : message);
    }

    private void cancelPendingModel() {
        if (pendingModel != null) {
            resourceLoader.asyncCancelLoad();
            assetLoader.destroyAsset(pendingModel);
        }
        pendingModel = null;
        pendingAnimator = null;
        pendingMetadata = null;
    }

    private void loadRoom() {
        room = loadWorldAsset(budgetDevice ? "world/booth-prelit.glb" : "world/booth.glb", !budgetDevice);
        if (room == null) return;
        float[] transform = new float[16];
        Matrix.setIdentityM(transform, 0);
        Matrix.scaleM(transform, 0, .83f, .80f, .87f);
        setAssetTransform(room, transform);
        updateRoomVisibility();
    }

    private void updateRoomVisibility() {
        if (room == null) return;
        int next = room.getFirstEntityByName(ambientOcclusion ? "BoothOccluded" : "BoothOpen");
        if (next == 0) {
            int[] panels = room.getRenderableEntities();
            if (panels.length == 0) return;
            next = panels[0];
        }
        if (visibleRoom == next) return;
        if (visibleRoom != 0) scene.removeEntity(visibleRoom);
        scene.addEntity(next);
        visibleRoom = next;
    }

    private void loadProjectedShadow() {
        projectedShadow = loadWorldAsset("world/shadow.glb", false);
        if (projectedShadow == null) return;
        positionProjectedShadow(0f, 0f, 1f);
    }

    private void loadContactOcclusion() {
        contactOcclusion = loadWorldAsset("world/contact-ao.glb", false);
        if (contactOcclusion == null) return;
        leftContact = contact("ContactAOLeft", .007f);
        rightContact = contact("ContactAORight", .008f);
    }

    private FootContact contact(String name, float height) {
        int entity = contactOcclusion.getFirstEntityByName(name);
        RenderableManager manager = engine.getRenderableManager();
        int instance = entity == 0 ? 0 : manager.getInstance(entity);
        return instance == 0 ? null : new FootContact(entity, height, manager.getMaterialInstanceAt(instance, 0));
    }

    private FootPose footPose(FootContact contact, FilamentAsset avatar, String bone) {
        if (contact == null || bone == null) return null;
        int entity = avatar.getFirstEntityByName(bone);
        TransformManager transforms = engine.getTransformManager();
        int instance = entity == 0 ? 0 : transforms.getInstance(entity);
        return instance == 0 ? null : new FootPose(entity, transforms.getWorldTransform(instance, footWorld)[13]);
    }

    private void bindContact(FootContact contact, FootPose pose) {
        if (contact == null) return;
        contact.bone = pose == null ? 0 : pose.entity;
        contact.restHeight = pose == null ? 0f : pose.height;
    }

    private void updateContacts() {
        boolean followBody = boundMotion != null || musicDance.active(reducedMotion) || standingIdle != null;
        updateContact(leftContact, followBody);
        updateContact(rightContact, followBody);
        if (followBody && projectedShadow != null && leftContact != null && rightContact != null
                && leftContact.positioned && rightContact.positioned) {
            float separation = Math.abs(leftContact.x - rightContact.x);
            float x = (leftContact.x + rightContact.x) * .5f;
            float z = (leftContact.z + rightContact.z) * .5f;
            TransformManager transforms = engine.getTransformManager();
            int head = standingIdle != null && standingIdle.sleeping() ? transforms.getInstance(headEntity) : 0;
            if (head != 0) {
                transforms.getWorldTransform(head, headWorld);
                float dx = headWorld[12] - x;
                float dz = headWorld[14] - z;
                positionProjectedShadow(x + dx * .5f, z + dz * .5f,
                        2.35f, .95f, (float) Math.toDegrees(Math.atan2(-dz, dx)));
            } else {
                positionProjectedShadow(x, z + .02f, Math.max(.65f, Math.min(1.45f, separation / .29f)));
            }
        }
    }

    private void updateContact(FootContact contact, boolean followBody) {
        if (contact == null) return;
        boolean enabled = ambientOcclusion && contact.bone != 0;
        contact.positioned = false;
        if (contact.bone == 0 || (!enabled && !followBody)) {
            setContactVisible(contact, false);
            return;
        }
        TransformManager transforms = engine.getTransformManager();
        int bone = transforms.getInstance(contact.bone);
        if (bone == 0) {
            setContactVisible(contact, false);
            return;
        }
        transforms.getWorldTransform(bone, footWorld);
        contact.x = footWorld[12];
        contact.z = footWorld[14];
        contact.positioned = Float.isFinite(contact.x) && Float.isFinite(contact.z) && Float.isFinite(footWorld[13]);
        float lift = Math.max(0f, footWorld[13] - contact.restHeight);
        float near = Math.max(0f, 1f - lift / .30f);
        float opacity = near * near;
        boolean visible = enabled && contact.positioned && opacity > .015f;
        setContactVisible(contact, visible);
        if (!visible) return;
        if (Math.abs(opacity - contact.opacity) > .015f) {
            contact.material.setParameter("baseColorFactor", .105f, .100f, .092f, opacity);
            contact.opacity = opacity;
        }
        Matrix.setIdentityM(contactTransform, 0);
        Matrix.translateM(contactTransform, 0, contact.x, contact.height, contact.z + .045f);
        Matrix.scaleM(contactTransform, 0, .50f + lift * .35f, 1f, .58f + lift * .35f);
        transforms.setTransform(transforms.getInstance(contact.entity), contactTransform);
    }

    private void setContactVisible(FootContact contact, boolean enabled) {
        if (enabled == contact.visible) return;
        if (enabled) scene.addEntity(contact.entity);
        else scene.removeEntity(contact.entity);
        contact.visible = enabled;
    }

    private static final class FootContact {
        final int entity;
        final float height;
        final MaterialInstance material;
        int bone;
        float restHeight;
        float x;
        float z;
        float opacity = -1f;
        boolean visible;
        boolean positioned;

        FootContact(int entity, float height, MaterialInstance material) {
            this.entity = entity;
            this.height = height;
            this.material = material;
        }
    }

    private record FootPose(int entity, float height) {}

    private void alignProjectedShadow(FilamentAsset model, VrmAsset.Prepared metadata) {
        if (projectedShadow == null) return;
        String leftName = metadata.humanoid().get("leftFoot");
        String rightName = metadata.humanoid().get("rightFoot");
        TransformManager transforms = engine.getTransformManager();
        int left = leftName == null ? 0 : transforms.getInstance(model.getFirstEntityByName(leftName));
        int right = rightName == null ? 0 : transforms.getInstance(model.getFirstEntityByName(rightName));
        if (left == 0 || right == 0) {
            positionProjectedShadow(0f, 0f, 1f);
            return;
        }
        float[] leftFoot = transforms.getWorldTransform(left, new float[16]);
        float[] rightFoot = transforms.getWorldTransform(right, new float[16]);
        float x = (leftFoot[12] + rightFoot[12]) * .5f;
        float z = (leftFoot[14] + rightFoot[14]) * .5f + .02f;
        float widthScale = Math.max(.65f, Math.min(1.45f, Math.abs(leftFoot[12] - rightFoot[12]) / .29f));
        if (Float.isFinite(x) && Float.isFinite(z) && Float.isFinite(widthScale)) {
            positionProjectedShadow(x, z, widthScale);
        } else {
            positionProjectedShadow(0f, 0f, 1f);
        }
    }

    private void positionProjectedShadow(float x, float z, float widthScale) {
        positionProjectedShadow(x, z, widthScale, 1f, 0f);
    }

    private void positionProjectedShadow(float x, float z, float widthScale, float depthScale, float rotation) {
        Matrix.setIdentityM(shadowTransform, 0);
        Matrix.translateM(shadowTransform, 0, x, .003f, z);
        if (rotation != 0f) Matrix.rotateM(shadowTransform, 0, rotation, 0f, 1f, 0f);
        Matrix.scaleM(shadowTransform, 0, widthScale, 1f, depthScale);
        setAssetTransform(projectedShadow, shadowTransform);
    }

    private FilamentAsset loadWorldAsset(String path, boolean receiveShadows) {
        FilamentAsset asset = null;
        try {
            asset = assetLoader.createAsset(readBundled(path));
            if (asset == null) throw new IOException("Invalid GLB data");
            resourceLoader.loadResources(asset);
            asset.releaseSourceData();
            setShadows(asset, false, receiveShadows);
            return asset;
        } catch (IOException | RuntimeException error) {
            Log.e(TAG, "Could not load booth asset " + path, error);
            removeAsset(asset);
            return null;
        }
    }

    private void setAssetTransform(FilamentAsset asset, float[] transform) {
        TransformManager transforms = engine.getTransformManager();
        transforms.setTransform(transforms.getInstance(asset.getRoot()), transform);
    }

    private float[] normalize(FilamentAsset asset) throws IOException {
        Box bounds = asset.getBoundingBox();
        float[] center = bounds.getCenter();
        float[] half = bounds.getHalfExtent();
        if (!Float.isFinite(half[1]) || half[1] <= .0001f) {
            throw new IOException("模型没有可展示的高度。");
        }
        float scale = FIGURE_HEIGHT / (2f * half[1]);
        float[] transform = new float[16];
        Matrix.setIdentityM(transform, 0);
        Matrix.translateM(transform, 0, -center[0] * scale,
                (half[1] - center[1]) * scale, -center[2] * scale);
        Matrix.scaleM(transform, 0, scale, scale, scale);
        TransformManager transforms = engine.getTransformManager();
        transforms.setTransform(transforms.getInstance(asset.getRoot()), transform);
        return new float[] {2f * half[0] * scale, 2f * half[2] * scale};
    }

    private void setShadows(FilamentAsset asset, boolean cast, boolean receive) {
        RenderableManager manager = engine.getRenderableManager();
        for (int entity : asset.getRenderableEntities()) {
            int instance = manager.getInstance(entity);
            manager.setCastShadows(instance, cast);
            manager.setReceiveShadows(instance, receive);
            if (cast && !budgetDevice) manager.setScreenSpaceContactShadows(instance, true);
        }
    }

    private void renderFrame(long now) {
        if (!running || destroyed) return;
        choreographer.postFrameCallback(frameCallback);
        if (reportStartNanos == 0L) reportStartNanos = now;
        reportCallbacks++;
        finishModelLoad();
        if (swapChain != null && uiHelper.isReadyToRender() &&
                (lastFrameNanos == 0L || now - lastFrameNanos >= frameIntervalNanos)) {
            lastFrameNanos = now;
            reportAttempts++;
            long attemptStart = System.nanoTime();
            boolean began = renderer.beginFrame(swapChain, now);
            long poseStart = System.nanoTime();
            reportBeginNanos += poseStart - attemptStart;
            if (began) {
                float delta = lastSubmittedNanos == 0L ? 0f :
                        Math.min(.08f, (now - lastSubmittedNanos) / 1_000_000_000f);
                lastSubmittedNanos = now;
                updateCamera(delta);
                FuiProjection.Frame fui = projection.update(camera, width, height, yaw + 10f, delta, reducedMotion);
                if (fui != null) listener.onFuiFrame(fui);
                updateModel(delta);
                long drawStart = System.nanoTime();
                renderer.render(view);
                renderer.endFrame();
                reportPoseNanos += drawStart - poseStart;
                reportSubmitNanos += System.nanoTime() - drawStart;
                reportSubmitted++;
            }
        }
        logFrameReport(now);
    }

    private void logFrameReport(long now) {
        long elapsed = now - reportStartNanos;
        if (elapsed < FRAME_REPORT_INTERVAL) return;
        float seconds = elapsed / 1_000_000_000f;
        int populated = reportSubmitted > 0 ? renderer.getFrameInfoHistory(recentFrames) : 0;
        long gpuNanos = 0L;
        int gpuSamples = 0;
        for (int index = 0; index < populated; index++) {
            Renderer.FrameInfo frame = recentFrames[index];
            long duration = frame.denoisedGpuFrameDuration > 0L
                    ? frame.denoisedGpuFrameDuration : frame.gpuFrameDuration;
            if (duration > 0L) {
                gpuNanos += duration;
                gpuSamples++;
            }
        }
        Log.i(TAG, String.format(Locale.ROOT,
                "GLES frames %.2fs %dx%d callbacks=%d attempted=%d submitted=%d fps=%.2f beginMs=%.2f poseMs=%.2f submitMs=%.2f lighting=%s fxaa=%s gpuMs=%.2f gpuSamples=%d clothMs=%.2f clothContacts=%d",
                seconds, width, height, reportCallbacks, reportAttempts, reportSubmitted,
                reportSubmitted / seconds, averageMillis(reportBeginNanos, reportAttempts),
                averageMillis(reportPoseNanos, reportSubmitted), averageMillis(reportSubmitNanos, reportSubmitted),
                budgetDevice ? "prelit" : "dynamic", antialias,
                gpuSamples > 0 ? averageMillis(gpuNanos, gpuSamples) : -1d, gpuSamples,
                averageMillis(reportClothNanos, reportSubmitted), reportClothContacts));
        resetFrameReport(now);
    }

    private static Renderer.FrameInfo[] createFrameHistory() {
        Renderer.FrameInfo[] history = new Renderer.FrameInfo[8];
        for (int index = 0; index < history.length; index++) history[index] = new Renderer.FrameInfo();
        return history;
    }

    private void resetFrameReport(long now) {
        reportStartNanos = now;
        reportBeginNanos = 0L;
        reportPoseNanos = 0L;
        reportClothNanos = 0L;
        reportClothContacts = 0;
        reportSubmitNanos = 0L;
        reportCallbacks = 0;
        reportAttempts = 0;
        reportSubmitted = 0;
    }

    private static double averageMillis(long nanos, int count) {
        return count == 0 ? 0d : nanos / (count * 1_000_000d);
    }

    private void updateModel(float delta) {
        if (currentAnimator == null) return;
        boolean solveCloth = !reducedMotion;
        if (avatarFace != null) avatarFace.restoreAnimatedEyes();
        if (boundMotion != null) {
            float duration = boundMotion.duration();
            if (!reducedMotion && duration > 0f) animationTime = (animationTime + delta) % duration;
            boundMotion.apply(animationTime);
        } else if (musicDance.apply(delta, reducedMotion, standingIdle)) {
            reportPosture();
        } else if (currentAnimator.getAnimationCount() > 0) {
            if (cloth != null) cloth.restore();
            solveCloth = false;
            if (!reducedMotion) animationTime += delta;
            float duration = currentAnimator.getAnimationDuration(0);
            currentAnimator.applyAnimation(0, duration > 0f ? animationTime % duration : 0f);
        } else if (standingIdle != null) {
            standingIdle.apply(reducedMotion ? 0f : delta);
            reportPosture();
        } else if (motion != null) {
            motion.update(delta);
        }
        if (avatarFace != null && (boundMotion == null || speakingMouth > 0f)) {
            float glance = !reducedMotion && !musicDance.active(false) && boundMotion == null ? projection.glance() : 0f;
            avatarFace.update(reducedMotion ? 0f : delta, reducedMotion ? 0f : observerYaw + glance,
                    reducedMotion ? 0f : observerPitch, standingIdle != null && standingIdle.sleeping(),
                    standingIdle != null && standingIdle.reacting(),
                    AvatarExpressions.Channel.A, reducedMotion ? 0f : speakingMouth);
        }
        updateLedge();
        if (cloth != null) {
            if (solveCloth) {
                long start = System.nanoTime();
                reportClothContacts += cloth.update(delta, ledgeSurface);
                reportClothNanos += System.nanoTime() - start;
            } else {
                cloth.restore();
            }
        }
        currentAnimator.updateBoneMatrices();
        updateContacts();
    }

    private void updateLedge() {
        if (ledge == null) return;
        float seat = standingIdle == null ? 0f : standingIdle.seatWeight();
        boolean visible = hipsEntity != 0 && (ledgeVisible ? seat > .53f : seat >= 1f);
        TransformManager transforms = engine.getTransformManager();
        int hips = visible && !ledgeVisible ? transforms.getInstance(hipsEntity) : 0;
        if (visible && !ledgeVisible && hips == 0) return;
        if (visible == ledgeVisible) return;
        ledgeVisible = visible;
        if (visible) {
            transforms.getWorldTransform(hips, headWorld);
            float top = Math.max(.22f, headWorld[13] - FIGURE_HEIGHT * .102f);
            Matrix.setIdentityM(ledgeTransform, 0);
            Matrix.translateM(ledgeTransform, 0, headWorld[12], 0f, headWorld[14] - .15f);
            Matrix.scaleM(ledgeTransform, 0, 1f, top, 1f);
            setAssetTransform(ledge, ledgeTransform);
            Box bounds = ledge.getBoundingBox();
            float[] center = bounds.getCenter(), half = bounds.getHalfExtent();
            ledgeSurface = new ClothDynamics.Surface(
                    ledgeTransform[12] + center[0] - half[0], ledgeTransform[12] + center[0] + half[0],
                    ledgeTransform[14] + center[2] - half[2], ledgeTransform[14] + center[2] + half[2],
                    ledgeTransform[13] + (center[1] + half[1]) * top);
            scene.addEntities(ledge.getEntities());
        } else {
            ledgeSurface = null;
            scene.removeEntities(ledge.getEntities());
        }
    }

    private void updateProjection() {
        camera.setProjection(FIELD_OF_VIEW, (double) width / height, .08, 30, Camera.Fov.VERTICAL);
    }

    private void updateCamera(float delta) {
        float response = reducedMotion ? 1f : 1f - (float) Math.exp(-11f * delta);
        float difference = ((wantedYaw - yaw + 540f) % 360f) - 180f;
        yaw = (yaw + response * difference + 360f) % 360f;
        pitch += (wantedPitch - pitch) * response;

        double horizontal = Math.toRadians(yaw + 10f);
        double elevation = Math.toRadians(Math.max(-6f, Math.min(72f, pitch + 8f)));
        double overview = Math.max(0, Math.min(1, (elevation - .31) / .93));
        overview = overview * overview * (3 - 2 * overview);
        double sin = Math.sin(horizontal);
        double cos = Math.cos(horizontal);
        double projectedWidth = Math.abs(cos) * figureWidth + Math.abs(sin) * figureDepth;
        double projectedDepth = Math.abs(sin) * figureWidth + Math.abs(cos) * figureDepth;
        double byHeight = FIGURE_HEIGHT / (2 * FIELD_TANGENT * .72) * (1 - overview * .16);
        double byWidth = projectedWidth / (2 * FIELD_TANGENT * ((double) width / height) * .92)
                + projectedDepth * .18;
        double distance = Math.max(byHeight, byWidth);
        double targetY = FIGURE_HEIGHT * (.505 - .073 * overview);
        float rest = standingIdle != null && standingIdle.sleeping() ? 1f : 0f;
        restFraming += (rest - restFraming) * response;
        double recumbentFit = FIGURE_HEIGHT / (2 * FIELD_TANGENT * ((double) width / height) * .75);
        distance += Math.max(0, recumbentFit - distance) * restFraming;
        targetY -= FIGURE_HEIGHT * .24f * restFraming * (1 - overview * .4);
        double seated = standingIdle == null ? 0 : standingIdle.seatWeight();
        targetY -= FIGURE_HEIGHT * .12f * seated;
        insetFraming += (controlInset - insetFraming) * response;
        distance *= 1 + insetFraming * .93;
        targetY -= FIGURE_HEIGHT * .76 * insetFraming;
        double radius = distance * Math.cos(elevation);
        camera.lookAt(radius * sin, targetY + distance * Math.sin(elevation), radius * cos,
                0, targetY, 0, 0, 1, 0);
    }

    private void updateScanner() {
        if (destroyed) return;
        boolean active = calibration && scanProgress > 0f && scanProgress < 1f;
        if (scannerVisible != active) {
            scannerVisible = active;
            if (active) {
                if (scanner != null) scene.addEntities(scanner.getEntities());
                if (!budgetDevice) scene.addEntity(scanLight);
            } else {
                if (scanner != null) scene.removeEntities(scanner.getEntities());
                if (!budgetDevice) scene.removeEntity(scanLight);
            }
        }
        if (!active) return;
        float height = .23f + 2.38f * scanProgress;
        if (scanner != null) {
            Matrix.setIdentityM(scanTransform, 0);
            Matrix.translateM(scanTransform, 0, 0f, height, 0f);
            float radiusScale = Math.max(1f, Math.min(1.25f, Math.max(figureWidth, figureDepth) * .56f));
            Matrix.scaleM(scanTransform, 0, radiusScale, 1f, radiusScale);
            setAssetTransform(scanner, scanTransform);
        }
        if (!budgetDevice) {
            LightManager lights = engine.getLightManager();
            int instance = lights.getInstance(scanLight);
            lights.setPosition(instance, 0f, height, .42f);
            lights.setIntensity(instance, 720f);
        }
    }

    private void releaseSwapChain() {
        displayHelper.detach();
        if (swapChain != null) {
            engine.destroySwapChain(swapChain);
            swapChain = null;
            engine.flushAndWait();
        }
    }

    private void removeAsset(FilamentAsset asset) {
        if (asset == null) return;
        scene.removeEntities(asset.getEntities());
        assetLoader.destroyAsset(asset);
    }

    private void destroyLight(int light) {
        scene.removeEntity(light);
        engine.destroyEntity(light);
        entities.destroy(light);
    }

    private ByteBuffer readBundled(String path) throws IOException {
        try (AssetFileDescriptor descriptor = context.getAssets().openFd(path);
                FileInputStream source = descriptor.createInputStream()) {
            long size = descriptor.getLength();
            if (size > 0L && size <= MAX_MODEL_BYTES) {
                return source.getChannel().map(FileChannel.MapMode.READ_ONLY,
                        descriptor.getStartOffset(), size).order(ByteOrder.LITTLE_ENDIAN);
            }
        } catch (IOException compressedAsset) {
            // AssetManager.open also reads ZIP-compressed assets.
        }
        try (InputStream source = context.getAssets().open(path)) {
            return readStream(source);
        }
    }

    private static ByteBuffer readStream(InputStream source) throws IOException {
        return readStream(source, MAX_MODEL_BYTES, "模型超过 48 MB。");
    }

    private static ByteBuffer readStream(InputStream source, int limit, String tooLarge) throws IOException {
        ModelBytes output = new ModelBytes();
        byte[] block = new byte[64 * 1024];
        for (int count; (count = source.read(block)) >= 0;) {
            if (Thread.currentThread().isInterrupted()) throw new IOException("读取已取消。");
            if (output.size() + count > limit) throw new IOException(tooLarge);
            output.write(block, 0, count);
        }
        return output.copyToDirectBuffer();
    }

    private static final class ModelBytes extends ByteArrayOutputStream {
        ByteBuffer copyToDirectBuffer() {
            ByteBuffer buffer = ByteBuffer.allocateDirect(count).order(ByteOrder.LITTLE_ENDIAN);
            buffer.put(buf, 0, count);
            buffer.flip();
            return buffer;
        }
    }
}
