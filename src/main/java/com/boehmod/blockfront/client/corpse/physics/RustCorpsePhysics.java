package com.boehmod.blockfront.client.corpse.physics;

import com.classfront.classfrontmod.client.corpse.physics.BlockCollider;
import com.classfront.classfrontmod.client.corpse.physics.RigidBodyHandle;
import com.classfront.classfrontmod.client.corpse.physics.Transform;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.joml.Quaterniondc;
import org.joml.Vector3dc;

/**
 * {@code corpse_physics} 原生物理库（Rust + rapier）的 JNI 绑定。
 *
 * <p><strong>为什么这个类住在 {@code com.boehmod.blockfront} 包而不是我们自己的包名？</strong>
 * JNI 的导出符号把宿主类的全限定名一起编码进去了，库里导出的名字是
 * {@code Java_com_boehmod_blockfront_client_corpse_physics_RustCorpsePhysics_*}。
 * 只要包名/类名错一个字符，{@code System.load} 能成功但解析 native 方法时会抛
 * {@code UnsatisfiedLinkError}。这块二进制是按 Ricci（BlockFront）的包发布的，
 * 所以 Java 侧必须原样对齐这个全限定名。<em>不要重命名为 classfrontmod 包。</em></p>
 *
 * <p>加载失败时 {@link #LOADED} 为 false，全系统静默降级：不生成布娃娃，实体走原版死亡消失。
 * 任何一步异常都不能崩游戏。</p>
 */
public class RustCorpsePhysics {
    private static final String LIB = "corpse_physics";
    private static final String TMP_PREFIX = "corpse_physics_natives";
    private static final boolean WINDOWS = System.getProperty("os.name").toLowerCase().contains("win");
    private static final boolean MAC = System.getProperty("os.name").toLowerCase().contains("mac");

    /** 原生库是否可用。所有布娃娃功能都要先判它。 */
    public static boolean LOADED = false;
    /** 加载失败的原因（只用于一次性日志）。 */
    public static Throwable FAILURE = null;

    /** 依 OS/架构挑出对应的库文件名。 */
    public static String libraryName() {
        String arch = System.getProperty("os.arch").equals("arm")
                || System.getProperty("os.arch").startsWith("aarch64") ? "aarch64" : "x86_64";
        if (WINDOWS) {
            return LIB + "_" + arch + "_windows.dll";
        }
        return MAC ? LIB + "_" + arch + "_macos.dylib" : LIB + "_" + arch + "_linux.so";
    }

    private static void load() {
        String file = libraryName();
        try (InputStream in = RustCorpsePhysics.class.getResourceAsStream("/natives/" + file)) {
            if (in == null) {
                throw new FileNotFoundException(file);
            }
            Path tmp = Files.createTempFile(TMP_PREFIX, null);
            Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
            System.load(tmp.toAbsolutePath().toString());
            LOADED = true;
        } catch (Throwable t) {
            LOADED = false;
            FAILURE = t;
        }
    }

    // ------------------------------------------------------------------ 世界

    public static native void initialize(double gx, double gy, double gz);

    public static native void tick(double dt);

    public static native void clearLevel();

    // ------------------------------------------------------------------ 刚体

    public static native void createObject(int id, double[] pose7, double ox, double oy, double oz, double scale);

    public static native void removeObject(int id);

    public static native double[] getPose(int id);

    public static native void getPoseInto(int id, double[] out);

    public static native void addLinearAngularVelocities(
            int id, double lx, double ly, double lz, double ax, double ay, double az);

    public static native void multiplyVelocities(int id, double factor);

    public static native void addRagdollConstraint(
            int idA, int idB,
            double pivotAx, double pivotAy, double pivotAz, double frameAqx, double frameAqy, double frameAqz, double frameAqw,
            double pivotBx, double pivotBy, double pivotBz, double frameBqx, double frameBqy, double frameBqz, double frameBqw,
            double limitX, double limitY, double limitZ, double maxAngle);

    // ------------------------------------------------------------ 地形碰撞体

    public static native void addChunk(int cx, int cy, int cz, int[] blockIds);

    public static native void removeChunk(int cx, int cy, int cz);

    public static native void changeBlock(int x, int y, int z, int colliderId);

    public static native int uploadBlock();

    public static native void addBox(int blockId, double[] minmax);

    // -------------------------------------------------------------- 辅助构造

    /** 建一个刚体：位姿 + 局部半尺寸(ox,oy,oz) + 缩放，返回句柄。 */
    public static RigidBodyHandle createBody(int id, Transform pose, Vector3dc halfExtents, double scale) {
        createObject(id, pose.toArray(), halfExtents.x(), halfExtents.y(), halfExtents.z(), scale);
        return new RigidBodyHandle(id);
    }

    /** 开始烘焙一个方块碰撞体。 */
    public static BlockCollider uploadBlockCollider() {
        return new BlockCollider(uploadBlock());
    }

    static {
        load();
    }
}
