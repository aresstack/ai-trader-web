package com.aresstack.aitrader.adapter.avatar;

import com.jme3.app.SimpleApplication;
import com.jme3.asset.plugins.ClasspathLocator;
import com.jme3.bounding.BoundingBox;
import com.jme3.light.AmbientLight;
import com.jme3.light.DirectionalLight;
import com.jme3.material.TechniqueDef;
import com.jme3.math.ColorRGBA;
import com.jme3.math.FastMath;
import com.jme3.math.Quaternion;
import com.jme3.math.Vector3f;
import com.jme3.post.SceneProcessor;
import com.jme3.profile.AppProfiler;
import com.jme3.renderer.Camera;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.ViewPort;
import com.jme3.renderer.queue.RenderQueue;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeContext;
import com.jme3.texture.FrameBuffer;
import com.jme3.texture.Image;
import com.jme3.texture.Texture2D;
import com.jme3.util.BufferUtils;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * One advisor as a three-dimensional figure, drawn live into a picture that no window of the engine shows: every
 * finished picture is handed to a {@link Screen}. The engine runs on a thread of its own with its own drawing
 * context, so it neither waits for nor holds up the windows of the application.
 *
 * <p>There is one engine for the whole program. It starts with the first figure and then stays: while no figure
 * is being drawn its thread sleeps and uses no processor or graphics time. One figure is drawn at a time; opening
 * another takes the place of the one before. {@link #shutdown()} ends the engine when the program ends.</p>
 */
public final class AvatarStage implements AutoCloseable {
    /** Receives every finished picture, on the engine's thread. */
    public interface Screen {
        /**
         * @param bgra rows from top to bottom, four bytes a pixel (blue, green, red, alpha); only valid during the
         *             call
         */
        void show(ByteBuffer bgra, int width, int height);
    }

    /** Every picture has this size; whoever shows it scales it to the room there is. */
    public static final int WIDTH = 800;
    public static final int HEIGHT = 800;
    /** How much of the figure's height the picture shows, from the top of the hair down; the rest is cut off below. */
    private static final float SEEN = 0.77f;

    private static final int PICTURES_A_SECOND = 30;
    private static final Object ONE_AT_A_TIME = new Object();
    private static Engine engine;
    private static AvatarStage drawing;

    private final Show show;
    private volatile boolean open = true;

    private AvatarStage(Show show) {
        this.show = show;
    }

    /**
     * Starts drawing the figure of an advisor. A figure that is being drawn elsewhere stops: its last picture
     * stays with whoever shows it. The very first figure takes a second or two; not for the UI thread.
     *
     * @param model  the figure's glTF file on the class path, e.g. {@code avatars/politik.glb}
     * @param acting decides how the figure holds itself at every moment
     * @throws AvatarUnavailableException when this computer cannot draw the figure
     */
    public static AvatarStage open(String model, Acting acting, Screen screen) {
        synchronized (ONE_AT_A_TIME) {
            if (drawing != null) drawing.close();
            if (engine == null || engine.over) engine = start();
            Show show = new Show(model, acting, screen);
            engine.put(show);
            try {
                if (!show.first.await(20, TimeUnit.SECONDS)) {
                    engine.put(null);
                    throw new AvatarUnavailableException("Die 3D-Figur wurde nicht gezeichnet.");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                engine.put(null);
                throw new AvatarUnavailableException("Die 3D-Darstellung wurde unterbrochen.");
            }
            if (show.failure != null) {
                throw new AvatarUnavailableException("Die 3D-Figur lässt sich nicht zeichnen: " + show.failure);
            }
            drawing = new AvatarStage(show);
            return drawing;
        }
    }

    private static Engine start() {
        Logger.getLogger("com.jme3").setLevel(Level.SEVERE); // the engine reports every start in detail
        Engine starting = new Engine();
        AppSettings settings = new AppSettings(true);
        // The engine's own surface is never looked at; the figure is drawn into a picture of its own size.
        settings.setResolution(16, 16);
        settings.setRenderer(AppSettings.LWJGL_OPENGL32);
        settings.setAudioRenderer(null);
        settings.setFrameRate(PICTURES_A_SECOND);
        settings.setGammaCorrection(true);
        starting.setSettings(settings);
        starting.setShowSettings(false);
        starting.setPauseOnLostFocus(false);
        try {
            starting.start(JmeContext.Type.OffscreenSurface);
            if (!starting.started.await(20, TimeUnit.SECONDS)) {
                starting.end();
                throw new AvatarUnavailableException("Die 3D-Darstellung ist nicht gestartet.");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            starting.end();
            throw new AvatarUnavailableException("Die 3D-Darstellung wurde unterbrochen.");
        } catch (RuntimeException | LinkageError failure) {
            throw new AvatarUnavailableException("Die 3D-Darstellung ist hier nicht möglich: " + failure);
        }
        if (starting.failure != null) {
            throw new AvatarUnavailableException("Die 3D-Darstellung ist hier nicht möglich: " + starting.failure);
        }
        return starting;
    }

    /** False once this figure is no longer drawn, also when another figure took its place. */
    public boolean isOpen() {
        return open && !show.gone;
    }

    /** Stops drawing this figure; the engine goes to sleep. */
    @Override
    public void close() {
        synchronized (ONE_AT_A_TIME) {
            if (!open) return;
            open = false;
            if (drawing == this) {
                drawing = null;
                if (engine != null) engine.put(null);
            }
        }
    }

    /** Ends the engine and its thread, when the program ends. A later figure starts it again. */
    public static void shutdown() {
        synchronized (ONE_AT_A_TIME) {
            if (drawing != null) drawing.close();
            if (engine != null) engine.end();
            engine = null;
        }
    }

    /** One figure being drawn: what to draw, how large, and where the pictures go. */
    private static final class Show {
        final String model;
        final Acting acting;
        final Screen screen;
        final CountDownLatch first = new CountDownLatch(1);
        volatile Throwable failure;
        volatile boolean gone;

        Show(String model, Acting acting, Screen screen) {
            this.model = model;
            this.acting = acting;
            this.screen = screen;
        }
    }

    private static final class Engine extends SimpleApplication implements SceneProcessor {
        /** A part of the figure that changes shape, with the weight of each of its shapes. */
        private record Shaped(Geometry part, String[] names, float[] weights) { }

        private final CountDownLatch started = new CountDownLatch(1);
        private volatile Throwable failure;
        private volatile boolean over;

        /** What is to be drawn next; handed over from other threads. */
        private final Object desk = new Object();
        private Show wanted;
        private boolean changed;

        // Everything below belongs to the engine's thread.
        private Show show;
        private Node scene;
        private ViewPort view;
        private FrameBuffer target;
        /** Drawn with several samples per pixel so edges come out smooth; null where one sample is asked for. */
        private FrameBuffer smooth;
        private final List<Shaped> shaped = new ArrayList<>();
        private final Map<String, Float> weights = new HashMap<>();
        /** The head as a part of its own, for figures built from separate pieces. */
        private Spatial head;
        /** The head as a joint of the skeleton, for figures with one continuous skin. */
        private com.jme3.anim.Joint headJoint;
        private final Quaternion headAtRest = new Quaternion();
        private final Quaternion headParent = new Quaternion();
        private final Quaternion headTurn = new Quaternion();
        private ByteBuffer read;
        private ByteBuffer upright;
        private double seconds;

        /** Sets the figure to draw; null puts the engine to sleep. */
        void put(Show next) {
            synchronized (desk) {
                wanted = next;
                changed = true;
                desk.notifyAll();
            }
        }

        void end() {
            over = true;
            synchronized (desk) {
                desk.notifyAll();
            }
            stop(true);
        }

        @Override
        public void simpleInitApp() {
            flyCam.setEnabled(false);
            setDisplayFps(false);
            setDisplayStatView(false);
            viewPort.setEnabled(false);
            guiViewPort.setEnabled(false);
            assetManager.registerLocator("", ClasspathLocator.class);
            renderManager.setPreferredLightMode(TechniqueDef.LightMode.SinglePassAndImageBased);
            renderManager.setSinglePassLightBatchSize(4);

            // One picture for the life of the engine; figures come and go in front of the same camera.
            target = new FrameBuffer(WIDTH, HEIGHT, 1);
            target.setDepthTarget(FrameBuffer.FrameBufferTarget.newTarget(Image.Format.Depth24));
            // Colours are worked out as light and stored the way screens expect them.
            Texture2D colours = new Texture2D(WIDTH, HEIGHT, Image.Format.RGBA8);
            colours.getImage().setColorSpace(com.jme3.texture.image.ColorSpace.sRGB);
            target.addColorTarget(FrameBuffer.FrameBufferTarget.newTarget(colours));
            target.setSrgb(true);
            view = renderManager.createMainView("figure", new Camera(WIDTH, HEIGHT));
            view.setClearFlags(true, true, true);
            view.setBackgroundColor(new ColorRGBA(0, 0, 0, 0));
            int samples = Integer.getInteger("aitrader.advisor.figure.samples", 4);
            if (samples > 1) {
                smooth = new FrameBuffer(WIDTH, HEIGHT, samples);
                smooth.setDepthTarget(FrameBuffer.FrameBufferTarget.newTarget(Image.Format.Depth24));
                Texture2D fine = new Texture2D(WIDTH, HEIGHT, samples, Image.Format.RGBA8);
                fine.getImage().setColorSpace(com.jme3.texture.image.ColorSpace.sRGB);
                smooth.addColorTarget(FrameBuffer.FrameBufferTarget.newTarget(fine));
                smooth.setSrgb(true);
            }
            view.setOutputFrameBuffer(smooth != null ? smooth : target);
            view.addProcessor(this);
            view.setEnabled(false);
            read = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
            upright = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
            started.countDown();
        }

        /** One round of the engine: sleeps while there is nothing to draw. */
        @Override
        public void update() {
            Show next = null;
            boolean change;
            synchronized (desk) {
                while (!changed && show == null && !over) {
                    try {
                        desk.wait();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                change = changed;
                if (change) next = wanted;
                changed = false;
            }
            if (change) {
                clear();
                if (next != null) {
                    try {
                        set(next);
                    } catch (RuntimeException | LinkageError problem) {
                        next.failure = problem;
                        next.first.countDown();
                        clear();
                    }
                }
                timer.reset(); // the time slept is not time the figure moved
            }
            super.update();
        }

        private void clear() {
            if (show != null) show.gone = true;
            show = null;
            if (scene != null) view.detachScene(scene);
            view.setEnabled(false);
            scene = null;
            head = null;
            headJoint = null;
            shaped.clear();
        }

        private void set(Show next) {
            scene = new Node("figure");
            // The file is read once; every figure on stage is a copy of it.
            Spatial figure = assetManager.loadModel(next.model);
            scene.attachChild(figure);
            // Only for looking a model over while it is built: the whole figure turned away from the viewer.
            float turned = Float.parseFloat(System.getProperty("aitrader.advisor.figure.turned", "0"));
            if (turned != 0) figure.rotate(0, turned * FastMath.DEG_TO_RAD, 0);
            figure.depthFirstTraversal(this::remember);
            // The control that hands the face shapes to the graphics card comes with the file, but in a copy of a
            // figure with a skeleton it still points at the parts of the original. So it is set up anew here.
            figure.depthFirstTraversal(part -> {
                while (part.getControl(com.jme3.anim.MorphControl.class) != null) {
                    part.removeControl(com.jme3.anim.MorphControl.class);
                }
            });
            if (!shaped.isEmpty()) figure.addControl(new com.jme3.anim.MorphControl());
            scene.updateGeometricState();
            camera(figure);
            light();
            view.attachScene(scene);
            view.setEnabled(true);
            seconds = 0;
            show = next;
        }

        private void remember(Spatial part) {
            if ("HeadPivot".equals(part.getName())) head = part;
            com.jme3.anim.SkinningControl skin = part.getControl(com.jme3.anim.SkinningControl.class);
            if (skin != null && headJoint == null) {
                headJoint = skin.getArmature().getJoint("HeadPivot");
                if (headJoint != null) {
                    skin.getArmature().update();
                    headAtRest.set(headJoint.getModelTransform().getRotation());
                    headParent.set(headJoint.getParent() == null ? Quaternion.IDENTITY
                            : headJoint.getParent().getModelTransform().getRotation());
                }
            }
            if (part instanceof Geometry geometry && geometry.getMesh().hasMorphTargets()) {
                String[] names = geometry.getMesh().getMorphTargetNames();
                shaped.add(new Shaped(geometry, names, new float[names.length]));
            }
        }

        /** A key light from the front left, a soft one from the right and one from behind for the outline. */
        private void light() {
            scene.addLight(new DirectionalLight(new Vector3f(0.5f, -0.45f, -1f).normalizeLocal(),
                    new ColorRGBA(1f, 0.96f, 0.9f, 1f).mult(1.5f)));
            scene.addLight(new DirectionalLight(new Vector3f(-1f, -0.1f, -0.5f).normalizeLocal(),
                    new ColorRGBA(0.75f, 0.85f, 1f, 1f).mult(0.45f)));
            scene.addLight(new DirectionalLight(new Vector3f(0.3f, -0.5f, 1f).normalizeLocal(),
                    new ColorRGBA(1f, 1f, 1f, 1f).mult(0.8f)));
            scene.addLight(new AmbientLight(new ColorRGBA(1f, 1f, 1f, 1f).mult(0.35f)));
        }

        /**
         * Framed like a portrait: a little air above the hair, the head large, and the shoulders and the chest run
         * out of the picture at the sides and below, so the figure's own rim is never seen.
         */
        private void camera(Spatial figure) {
            BoundingBox box = (BoundingBox) figure.getWorldBound();
            float fieldOfView = 24f;
            float top = box.getCenter().y + box.getYExtent();
            // Of the figure's height this share is in the picture, counted from the top.
            float seen = box.getYExtent() * 2 * SEEN;
            float air = seen * 0.05f;
            float halfHeight = (seen + air) / 2;
            Vector3f centre = new Vector3f(box.getCenter().x, top + air - halfHeight, box.getCenter().z);
            float aspect = (float) WIDTH / HEIGHT;
            float tangent = FastMath.tan(fieldOfView * FastMath.DEG_TO_RAD / 2);
            // Measured at the middle of the figure.
            float distance = halfHeight / tangent;
            Camera camera = view.getCamera();
            camera.setFrustumPerspective(fieldOfView, aspect, 0.1f, distance * 4);
            camera.setLocation(new Vector3f(centre.x, centre.y, centre.z + distance));
            camera.lookAt(centre, Vector3f.UNIT_Y);
        }

        @Override
        public void simpleUpdate(float sinceLast) {
            if (show == null) return;
            seconds += sinceLast;
            Pose pose = show.acting.pose(seconds);
            headTurn.fromAngles(pose.nod(), pose.turn(), pose.tilt());
            if (headJoint != null) {
                // Turned in the figure's own directions, whatever way the joint itself points.
                headJoint.setLocalRotation(headParent.inverse().multLocal(headTurn).multLocal(headAtRest));
            } else if (head != null) {
                head.setLocalRotation(headTurn);
            }
            weights.put("eyeBlink", pose.blink());
            weights.put("jawOpen", pose.jaw());
            for (Mouth mouth : Mouth.values()) weights.put(mouth.shape(), pose.mouth(mouth));
            for (Shaped part : shaped) {
                for (int i = 0; i < part.names().length; i++) {
                    part.weights()[i] = weights.getOrDefault(part.names()[i], 0f);
                }
                part.part().setMorphState(part.weights());
            }
            // The figure is not part of the engine's own scene, so it is brought up to date here.
            scene.updateLogicalState(sinceLast);
            scene.updateGeometricState();
        }

        // The picture is taken after every drawn frame.

        @Override
        public void postFrame(FrameBuffer out) {
            Show current = show;
            if (current == null) return;
            int width = WIDTH;
            int height = HEIGHT;
            read.clear();
            if (smooth != null) {
                // The samples are folded into one colour per pixel.
                renderer.copyFrameBuffer(smooth, target, true, false);
                out = target;
            }
            renderer.readFrameBufferWithFormat(out, read, Image.Format.BGRA8);
            // OpenGL counts rows from the bottom.
            int row = width * 4;
            for (int y = 0; y < height; y++) {
                read.limit((height - y) * row).position((height - 1 - y) * row);
                upright.position(y * row);
                upright.put(read);
                read.clear();
            }
            upright.clear();
            try {
                current.screen.show(upright, width, height);
            } finally {
                current.first.countDown();
            }
        }

        @Override public void initialize(RenderManager manager, ViewPort port) { }
        @Override public void reshape(ViewPort port, int w, int h) { }
        @Override public boolean isInitialized() { return true; }
        @Override public void preFrame(float sinceLast) { }
        @Override public void postQueue(RenderQueue queue) { }
        @Override public void cleanup() { }
        @Override public void setProfiler(AppProfiler profiler) { }

        @Override
        public void handleError(String message, Throwable problem) {
            failure = problem == null ? new IllegalStateException(message) : problem;
            Logger.getLogger(AvatarStage.class.getName()).log(Level.WARNING, "Die 3D-Darstellung ist ausgefallen: "
                    + message, problem);
            over = true;
            Show current = show;
            if (current != null) {
                current.failure = failure;
                current.gone = true;
                current.first.countDown();
            }
            started.countDown();
            stop();
        }
    }
}
