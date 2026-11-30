package com.adventurersbag.dimension;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Player-specific, persistent LIFO travel history. Every bag entry pushes the
 * exact location it came from; every successful exit pops exactly one entry.
 * This permits Overworld -> Bag A -> Bag B -> Bag A -> Overworld, even across
 * server restarts. Never pop an entry unless the teleport actually succeeds.
 */
public final class BagReturnPointStore {
    public static final String KEY = "adventurersbag:return_stack";
    private static final String ORIGIN_KEY="adventurersbag:journey_origin";
    private static final String ENTRIES_KEY = "Entries";
    public static final int MAX_DEPTH = 32;

    private BagReturnPointStore() { }

    public record Point(ResourceKey<Level> dimension, Vec3 position, float yaw, float pitch,
                        boolean submerged) {
        public Point(ResourceKey<Level> dimension, Vec3 position, float yaw, float pitch) {
            this(dimension, position, yaw, pitch, false);
        }
    }

    public static List<Point> history(ServerPlayer player){return read(player);}
    public static void restore(ServerPlayer player,List<Point> points){write(player,points);}
    public static void rememberOrigin(ServerPlayer player,Point point){player.getPersistentData().put(ORIGIN_KEY,encode(point));}
    public static Point origin(ServerPlayer player,java.util.function.Predicate<ResourceKey<Level>> isBag){
        var data=player.getPersistentData();
        Point saved=data.contains(ORIGIN_KEY,Tag.TAG_COMPOUND)?decode(data.getCompound(ORIGIN_KEY)):null;
        if(saved!=null&&!isBag.test(saved.dimension()))return saved;
        return read(player).stream().filter(p->!isBag.test(p.dimension())).findFirst().orElse(null);
    }

    /** Erase revisited bag cycles while keeping the earliest outside anchor and positions. */
    static List<Point> normalized(List<Point> history,ResourceKey<Level> current){
        var path=new ArrayList<Point>();
        for(var point:history){
            int previous=-1;for(int i=0;i<path.size();i++)if(path.get(i).dimension().equals(point.dimension())){previous=i;break;}
            if(previous<0)path.add(point);
            else while(path.size()>previous+1)path.remove(path.size()-1);
        }
        for(int i=0;i<path.size();i++)if(path.get(i).dimension().equals(current))return List.copyOf(path.subList(0,i));
        return List.copyOf(path);
    }
    static List<Point> entryHistory(List<Point> history,Point source,ResourceKey<Level> target,boolean fromBag){
        if(!fromBag)return List.of(source);
        var path=normalized(history,source.dimension());
        for(int i=0;i<path.size();i++)if(path.get(i).dimension().equals(target))return List.copyOf(path.subList(0,i));
        if(path.size()>=MAX_DEPTH)return null;
        var result=new ArrayList<>(path);result.add(source);return List.copyOf(result);
    }

    public static boolean push(ServerPlayer player, Point point) {
        List<Point> existing = read(player);
        if (existing.size() >= MAX_DEPTH) return false;
        List<Point> next = new ArrayList<>(existing);
        next.add(point);
        write(player, next);
        return true;
    }

    public static int depth(ServerPlayer player) {
        return read(player).size();
    }

    public static Point peek(ServerPlayer player) {
        List<Point> points = read(player);
        return points.isEmpty() ? null : points.get(points.size() - 1);
    }

    /** Pop only after verified teleport success. */
    public static void pop(ServerPlayer player) {
        List<Point> existing = read(player);
        if (existing.isEmpty()) return;
        List<Point> next = new ArrayList<>(existing);
        next.remove(next.size() - 1);
        write(player, next);
    }

    /** Called after a successful entry from a world outside all bag dimensions. */
    public static void startJourney(ServerPlayer player, Point outside) {
        rememberOrigin(player,outside);
        write(player, List.of(outside));
    }

    public static void clear(ServerPlayer player) {
        player.getPersistentData().remove(KEY);
        player.getPersistentData().remove(ORIGIN_KEY);
    }

    private static List<Point> read(ServerPlayer player) {
        var data = player.getPersistentData();
        if (data.contains(KEY, Tag.TAG_COMPOUND)) {
            return decodeStack(data.getCompound(KEY));
        }
        return List.of();
    }

    private static void write(ServerPlayer player, List<Point> points) {
        player.getPersistentData().put(KEY, encodeStack(points));
    }

    static CompoundTag encodeStack(List<Point> points) {
        if (points.size() > MAX_DEPTH) throw new IllegalArgumentException("Travel history is too deep");
        CompoundTag root = new CompoundTag();
        ListTag entries = new ListTag();
        for (Point point : points) entries.add(encode(point));
        root.put(ENTRIES_KEY, entries);
        return root;
    }

    static List<Point> decodeStack(CompoundTag root) {
        if (!root.contains(ENTRIES_KEY, Tag.TAG_LIST)) return List.of();
        ListTag entries = root.getList(ENTRIES_KEY, Tag.TAG_COMPOUND);
        if (entries.size() > MAX_DEPTH) return List.of();
        List<Point> points = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            Point point = decode(entries.getCompound(i));
            // Invalid partial history must never lead to the wrong dimension.
            if (point == null) return List.of();
            points.add(point);
        }
        return List.copyOf(points);
    }

    static CompoundTag encode(Point point) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Dimension", point.dimension().location().toString());
        tag.putDouble("X", point.position().x);
        tag.putDouble("Y", point.position().y);
        tag.putDouble("Z", point.position().z);
        tag.putFloat("Yaw", point.yaw());
        tag.putFloat("Pitch", point.pitch());
        tag.putBoolean("Submerged", point.submerged());
        return tag;
    }

    static Point decode(CompoundTag tag) {
        if (!tag.contains("Dimension", Tag.TAG_STRING)
                || !tag.contains("X", Tag.TAG_DOUBLE)
                || !tag.contains("Y", Tag.TAG_DOUBLE)
                || !tag.contains("Z", Tag.TAG_DOUBLE)
                || !tag.contains("Yaw", Tag.TAG_FLOAT)
                || !tag.contains("Pitch", Tag.TAG_FLOAT)) return null;
        try {
            ResourceLocation id = ResourceLocation.parse(tag.getString("Dimension"));
            double x = tag.getDouble("X"), y = tag.getDouble("Y"), z = tag.getDouble("Z");
            float yaw = tag.getFloat("Yaw"), pitch = tag.getFloat("Pitch");
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                    || !Float.isFinite(yaw) || !Float.isFinite(pitch)
                    || Math.abs(x) > 30_000_000 || Math.abs(z) > 30_000_000 || y < -2048 || y > 2048) return null;
            return new Point(ResourceKey.create(Registries.DIMENSION, id),
                    new Vec3(x, y, z), yaw, pitch, tag.getBoolean("Submerged"));
        } catch (RuntimeException invalid) {
            return null;
        }
    }
}
