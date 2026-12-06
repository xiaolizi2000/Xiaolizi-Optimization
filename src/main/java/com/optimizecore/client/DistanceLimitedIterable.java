package com.optimizecore.client;

import java.util.Iterator;
import java.util.NoSuchElementException;
import net.minecraft.world.entity.Entity;

/**
 * 惰性距离剔除迭代器。
 *
 * 不复制成 List，只在遍历时过滤，避免每帧new一个大数组造成 GC 压力。
 */
public final class DistanceLimitedIterable implements Iterable<Entity> {

    private final Iterable<Entity> source;
    private final Entity origin;
    private final double maxDistanceSq;

    public DistanceLimitedIterable(Iterable<Entity> source, Entity origin, double maxDistanceSq) {
        this.source = source;
        this.origin = origin;
        this.maxDistanceSq = maxDistanceSq;
    }

    @Override
    public Iterator<Entity> iterator() {
        return new CullingIterator(source.iterator());
    }

    private final class CullingIterator implements Iterator<Entity> {

        private final Iterator<Entity> delegate;
        private Entity next;
        private boolean ready;

        private CullingIterator(Iterator<Entity> delegate) {
            this.delegate = delegate;
        }

        @Override
        public boolean hasNext() {
            while (!ready && delegate.hasNext()) {
                Entity candidate = delegate.next();
                // 自己永远是 0 距离，不会被剔除
                if (candidate == origin || candidate.distanceToSqr(origin) <= maxDistanceSq) {
                    next = candidate;
                    ready = true;
                }
            }
            return ready;
        }

        @Override
        public Entity next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            Entity result = next;
            next = null;
            ready = false;
            return result;
        }
    }
}
