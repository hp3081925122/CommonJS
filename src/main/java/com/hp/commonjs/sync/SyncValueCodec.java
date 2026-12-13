package com.hp.commonjs.sync;

import com.hp.commonjs.CommonJS;
import com.hp.commonjs.config.SyncedConfigJS;
import com.mojang.serialization.DataResult;
import dev.latvian.mods.rhino.Callable;
import dev.latvian.mods.rhino.Context;
import dev.latvian.mods.rhino.Function;
import dev.latvian.mods.rhino.NativeArray;
import dev.latvian.mods.rhino.ScriptRuntime;
import dev.latvian.mods.rhino.Scriptable;
import dev.latvian.mods.rhino.ScriptableObject;
import dev.latvian.mods.rhino.Undefined;
import dev.latvian.mods.rhino.Wrapper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 跨端同步数据编解码与合法性校验器：
 * 负责 JS 值 <-> 规范 Java 数据结构 <-> NBT 载荷之间的无损转换，并拦截函数、实体、世界与循环引用。
 */
public final class SyncValueCodec {
    public static final int MAX_DEPTH = 16;
    public static final int MAX_NODES = 16384;

    private static final byte TYPE_NULL = 0;
    private static final byte TYPE_BOOL = 1;
    private static final byte TYPE_LONG = 2;
    private static final byte TYPE_DOUBLE = 3;
    private static final byte TYPE_STRING = 4;
    private static final byte TYPE_LIST = 5;
    private static final byte TYPE_MAP = 6;
    private static final byte TYPE_ITEM_STACK = 7;
    private static final byte TYPE_BLOCK_POS = 8;
    private static final byte TYPE_RESOURCE_LOCATION = 9;
    private static final byte TYPE_COMPOUND_TAG = 10;

    private SyncValueCodec() {
    }

    /**
     * 在 Rhino 上下文中抛出可被 JS try/catch 捕获的 TypeError；无上下文时回退为 IllegalArgumentException。
     */
    public static RuntimeException typeError(@Nullable Context cx, String message) {
        if (cx != null) {
            return ScriptRuntime.typeError(cx, message);
        }
        return new IllegalArgumentException(message);
    }

    /**
     * 将脚本传入的任意 JS/Java 值规范化为可安全存储与网络序列化的深拷贝对象。
     */
    public static @Nullable Object normalizeFromJs(Context cx, @Nullable Object raw) {
        int[] nodeCounter = new int[]{0};
        IdentityHashMap<Object, Boolean> visiting = new IdentityHashMap<>();
        return normalizeInternal(cx, raw, 0, nodeCounter, visiting);
    }

    /**
     * 对已规范化的值执行深拷贝，确保不同端或快照间绝不共享可变引用。
     */
    @SuppressWarnings("unchecked")
    public static @Nullable Object deepCopy(@Nullable Object value) {
        if (value == null || value instanceof Boolean || value instanceof Long || value instanceof Double
                || value instanceof String || value instanceof BlockPos || value instanceof Identifier) {
            return value;
        }
        if (value instanceof ItemStack stack) {
            return stack.copy();
        }
        if (value instanceof CompoundTag tag) {
            return tag.copy();
        }
        if (value instanceof List<?> list) {
            ArrayList<Object> copy = new ArrayList<>(list.size());
            for (Object item : list) {
                copy.add(deepCopy(item));
            }
            return copy;
        }
        if (value instanceof Map<?, ?> map) {
            LinkedHashMap<String, Object> copy = new LinkedHashMap<>(map.size());
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                copy.put(String.valueOf(entry.getKey()), deepCopy(entry.getValue()));
            }
            return copy;
        }
        return value;
    }

    /**
     * 将规范 Java 值转为普通原生 JS 值（用于 toArray / $toObject / onChange 快照与 RPC 负载）。
     */
    public static Object toPlainJs(Context cx, Scriptable scope, @Nullable Object canonical) {
        if (canonical == null) {
            return null;
        }
        if (canonical instanceof Boolean || canonical instanceof String) {
            return canonical;
        }
        if (canonical instanceof Long l) {
            if (l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) {
                return l.intValue();
            }
            return l.doubleValue();
        }
        if (canonical instanceof Double d) {
            return d;
        }
        if (canonical instanceof ItemStack stack) {
            return cx.javaToJS(stack.copy(), scope);
        }
        if (canonical instanceof BlockPos || canonical instanceof Identifier) {
            return cx.javaToJS(canonical, scope);
        }
        if (canonical instanceof CompoundTag tag) {
            return cx.javaToJS(tag.copy(), scope);
        }
        if (canonical instanceof List<?> list) {
            Object[] arr = new Object[list.size()];
            for (int i = 0; i < list.size(); i++) {
                arr[i] = toPlainJs(cx, scope, list.get(i));
            }
            return cx.newArray(scope, arr);
        }
        if (canonical instanceof Map<?, ?> map) {
            Scriptable obj = cx.newObject(scope);
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String k = String.valueOf(entry.getKey());
                obj.put(cx, k, obj, toPlainJs(cx, scope, entry.getValue()));
            }
            return obj;
        }
        return cx.javaToJS(canonical, scope);
    }

    /**
     * 将规范值编码为带类型标记的 CompoundTag，统一用于网络包、世界 SavedData 与玩家持久 NBT。
     */
    public static CompoundTag toNbt(@Nullable Object canonical, @Nullable HolderLookup.Provider registries) {
        CompoundTag out = new CompoundTag();
        if (canonical == null) {
            out.putByte("t", TYPE_NULL);
            return out;
        }
        if (canonical instanceof Boolean b) {
            out.putByte("t", TYPE_BOOL);
            out.putBoolean("v", b);
            return out;
        }
        if (canonical instanceof Long l) {
            out.putByte("t", TYPE_LONG);
            out.putLong("v", l);
            return out;
        }
        if (canonical instanceof Integer i) {
            out.putByte("t", TYPE_LONG);
            out.putLong("v", i.longValue());
            return out;
        }
        if (canonical instanceof Number n) {
            out.putByte("t", TYPE_DOUBLE);
            out.putDouble("v", n.doubleValue());
            return out;
        }
        if (canonical instanceof String s) {
            out.putByte("t", TYPE_STRING);
            out.putString("v", s);
            return out;
        }
        if (canonical instanceof List<?> list) {
            out.putByte("t", TYPE_LIST);
            ListTag tagList = new ListTag();
            for (Object item : list) {
                tagList.add(toNbt(item, registries));
            }
            out.put("v", tagList);
            return out;
        }
        if (canonical instanceof Map<?, ?> map) {
            out.putByte("t", TYPE_MAP);
            CompoundTag values = new CompoundTag();
            ListTag keyOrder = new ListTag();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String k = String.valueOf(entry.getKey());
                keyOrder.add(StringTag.valueOf(k));
                values.put(k, toNbt(entry.getValue(), registries));
            }
            out.put("k", keyOrder);
            out.put("v", values);
            return out;
        }
        if (canonical instanceof ItemStack stack) {
            out.putByte("t", TYPE_ITEM_STACK);
            if (!stack.isEmpty() && registries != null) {
                DataResult<Tag> encoded = ItemStack.OPTIONAL_CODEC.encodeStart(
                        registries.createSerializationContext(NbtOps.INSTANCE),
                        stack
                );
                encoded.result().ifPresent(tag -> out.put("v", tag));
            }
            return out;
        }
        if (canonical instanceof BlockPos pos) {
            out.putByte("t", TYPE_BLOCK_POS);
            out.putInt("x", pos.getX());
            out.putInt("y", pos.getY());
            out.putInt("z", pos.getZ());
            return out;
        }
        if (canonical instanceof Identifier rl) {
            out.putByte("t", TYPE_RESOURCE_LOCATION);
            out.putString("v", rl.toString());
            return out;
        }
        if (canonical instanceof CompoundTag tag) {
            out.putByte("t", TYPE_COMPOUND_TAG);
            out.put("v", tag.copy());
            return out;
        }
        throw new IllegalArgumentException("无法编码为同步 NBT 的类型: " + canonical.getClass().getName());
    }

    /**
     * 将带类型标记的 CompoundTag 解码回规范 Java 值。
     */
    public static @Nullable Object fromNbt(CompoundTag in, @Nullable HolderLookup.Provider registries) {
        if (in == null || !in.contains("t")) {
            return null;
        }
        byte type = in.getByteOr("t", (byte) 0);
        return switch (type) {
            case TYPE_NULL -> null;
            case TYPE_BOOL -> in.getBooleanOr("v", false);
            case TYPE_LONG -> in.getLongOr("v", 0L);
            case TYPE_DOUBLE -> in.getDoubleOr("v", 0.0);
            case TYPE_STRING -> in.getStringOr("v", "");
            case TYPE_LIST -> {
                ListTag tagList = in.getListOrEmpty("v");
                ArrayList<Object> list = new ArrayList<>(tagList.size());
                for (int i = 0; i < tagList.size(); i++) {
                    list.add(fromNbt(tagList.getCompoundOrEmpty(i), registries));
                }
                yield list;
            }
            case TYPE_MAP -> {
                CompoundTag values = in.getCompoundOrEmpty("v");
                ListTag keyOrder = in.getListOrEmpty("k");
                LinkedHashMap<String, Object> map = new LinkedHashMap<>();
                for (int i = 0; i < keyOrder.size(); i++) {
                    String k = keyOrder.getStringOr(i, "");
                    if (!k.isEmpty() && values.getCompound(k).isPresent()) {
                        map.put(k, fromNbt(values.getCompoundOrEmpty(k), registries));
                    }
                }
                // 兼容未写键序表的旧 NBT
                for (String k : values.keySet()) {
                    if (!map.containsKey(k) && values.getCompound(k).isPresent()) {
                        map.put(k, fromNbt(values.getCompoundOrEmpty(k), registries));
                    }
                }
                yield map;
            }
            case TYPE_ITEM_STACK -> {
                if (!in.contains("v") || registries == null) {
                    yield ItemStack.EMPTY;
                }
                DataResult<ItemStack> decoded = ItemStack.OPTIONAL_CODEC.parse(
                        registries.createSerializationContext(NbtOps.INSTANCE),
                        in.get("v")
                );
                yield decoded.resultOrPartial(err -> CommonJS.LOGGER.warn("[CommonJS] Failed to decode synced ItemStack: {}", err))
                        .orElse(ItemStack.EMPTY);
            }
            case TYPE_BLOCK_POS -> new BlockPos(in.getIntOr("x", 0), in.getIntOr("y", 0), in.getIntOr("z", 0));
            case TYPE_RESOURCE_LOCATION -> Identifier.tryParse(in.getStringOr("v", ""));
            case TYPE_COMPOUND_TAG -> in.getCompoundOrEmpty("v").copy();
            default -> null;
        };
    }

    /**
     * 比较两个规范化同步值是否逻辑相等（兼容 ItemStack 物品与数据组件比对）。
     */
    public static boolean valuesEqual(@Nullable Object a, @Nullable Object b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        if (a instanceof ItemStack sa && b instanceof ItemStack sb) {
            return sa.getCount() == sb.getCount() && ItemStack.isSameItemSameComponents(sa, sb);
        }
        return a.equals(b);
    }

    /**
     * 生成简洁可读的值摘要，用于 /commonjs dump 调试输出。
     */
    public static String summarize(@Nullable Object canonical) {
        if (canonical == null) {
            return "null";
        }
        if (canonical instanceof List<?> list) {
            return "Array(length=" + list.size() + ")";
        }
        if (canonical instanceof Map<?, ?> map) {
            return "Object(keys=" + map.size() + ")";
        }
        if (canonical instanceof ItemStack stack) {
            return "ItemStack(" + stack.getCount() + "x " + stack.getItem() + ")";
        }
        String text = String.valueOf(canonical);
        return text.length() > 80 ? text.substring(0, 77) + "..." : text;
    }

    private static @Nullable Object normalizeInternal(
            Context cx,
            @Nullable Object raw,
            int depth,
            int[] nodeCounter,
            IdentityHashMap<Object, Boolean> visiting
    ) {
        if (raw == null || raw == Undefined.INSTANCE || raw == Scriptable.NOT_FOUND) {
            return null;
        }
        if (depth > MAX_DEPTH) {
            throw typeError(cx, "同步数据嵌套深度超过上限 (" + MAX_DEPTH + ")，请检查是否存在过深嵌套");
        }
        if (++nodeCounter[0] > MAX_NODES) {
            throw typeError(cx, "同步数据节点数量超过上限 (" + MAX_NODES + ")，请避免在单个同步键中放入超大集合");
        }

        // 先处理 CommonJS 自身的同步句柄（取其底层快照副本）
        if (raw instanceof SyncedArrayJS sa) {
            return deepCopy(sa.snapshotList());
        }
        if (raw instanceof SyncedObjectJS so) {
            return deepCopy(so.snapshotMap());
        }
        if (raw instanceof SyncedValueJS sv) {
            return deepCopy(sv.getRawValue());
        }
        if (raw instanceof SyncedConfigJS sc) {
            return deepCopy(sc.snapshotMap());
        }

        // 解包 Rhino Java 包装器
        Object unwrapped = raw instanceof Wrapper wrapper ? wrapper.unwrap() : raw;
        if (unwrapped == null || unwrapped == Undefined.INSTANCE) {
            return null;
        }

        // 严格拒绝不可序列化的运行期对象与函数闭包
        if (unwrapped instanceof Function || unwrapped instanceof Callable) {
            throw typeError(cx, "同步数据不允许包含 JS 函数/闭包");
        }
        if (unwrapped instanceof Entity || unwrapped instanceof Level
                || unwrapped instanceof BlockEntity || unwrapped instanceof MinecraftServer) {
            throw typeError(cx, "同步数据不允许直接包含实体/世界/方块实体/服务端实例: " + unwrapped.getClass().getSimpleName());
        }

        if (unwrapped instanceof Boolean b) {
            return b;
        }
        if (unwrapped instanceof CharSequence cs) {
            return cs.toString();
        }
        if (unwrapped instanceof Number num) {
            double d = num.doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                throw typeError(cx, "同步数据不允许包含 NaN 或 Infinity");
            }
            if (num instanceof Byte || num instanceof Short || num instanceof Integer || num instanceof Long) {
                return num.longValue();
            }
            if (Math.floor(d) == d && d >= Long.MIN_VALUE && d <= Long.MAX_VALUE) {
                return (long) d;
            }
            return d;
        }
        if (unwrapped instanceof ItemStack stack) {
            return stack.copy();
        }
        if (unwrapped instanceof BlockPos pos) {
            return pos.immutable();
        }
        if (unwrapped instanceof Identifier rl) {
            return rl;
        }
        if (unwrapped instanceof CompoundTag tag) {
            return tag.copy();
        }

        // 环检测（集合、数组与 JS 对象）
        if (visiting.put(unwrapped, Boolean.TRUE) != null) {
            throw typeError(cx, "检测到同步数据存在循环引用，无法序列化");
        }
        try {
            if (unwrapped instanceof NativeArray nativeArr) {
                int len = (int) Math.min(nativeArr.getLength(), MAX_NODES);
                ArrayList<Object> list = new ArrayList<>(len);
                for (int i = 0; i < len; i++) {
                    Object elem = nativeArr.get(cx, i, nativeArr);
                    list.add(normalizeInternal(cx, elem == Scriptable.NOT_FOUND ? null : elem, depth + 1, nodeCounter, visiting));
                }
                return list;
            }
            if (unwrapped instanceof Collection<?> collection) {
                ArrayList<Object> list = new ArrayList<>(collection.size());
                for (Object item : collection) {
                    list.add(normalizeInternal(cx, item, depth + 1, nodeCounter, visiting));
                }
                return list;
            }
            if (unwrapped instanceof Object[] arr) {
                ArrayList<Object> list = new ArrayList<>(arr.length);
                for (Object item : arr) {
                    list.add(normalizeInternal(cx, item, depth + 1, nodeCounter, visiting));
                }
                return list;
            }
            if (unwrapped instanceof Map<?, ?> map) {
                LinkedHashMap<String, Object> out = new LinkedHashMap<>(map.size());
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    String k = String.valueOf(entry.getKey());
                    out.put(k, normalizeInternal(cx, entry.getValue(), depth + 1, nodeCounter, visiting));
                }
                return out;
            }
            if (unwrapped instanceof Scriptable scriptable) {
                Object[] ids = scriptable.getIds(cx);
                LinkedHashMap<String, Object> out = new LinkedHashMap<>(ids.length);
                for (Object id : ids) {
                    String k = String.valueOf(id);
                    Object v = id instanceof Integer idx
                            ? scriptable.get(cx, idx, scriptable)
                            : scriptable.get(cx, k, scriptable);
                    if (v != Scriptable.NOT_FOUND) {
                        out.put(k, normalizeInternal(cx, v, depth + 1, nodeCounter, visiting));
                    }
                }
                return out;
            }
        } finally {
            visiting.remove(unwrapped);
        }

        throw typeError(cx, "不支持同步的数据类型: " + unwrapped.getClass().getName()
                + "（仅支持基础类型、数组、对象、ItemStack、BlockPos、Identifier、CompoundTag）");
    }
}
