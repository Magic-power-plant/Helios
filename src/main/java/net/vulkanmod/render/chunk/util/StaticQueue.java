package net.vulkanmod.render.chunk.util;

import org.jetbrains.annotations.NotNull;

import java.util.Iterator;
import java.util.function.Consumer;

public class StaticQueue<T> implements Iterable<T> {
    final T[] queue;
    int position = 0;
    int limit = 0;
    final int capacity;
    private long revision;
    private int previousSize = -1;

    public StaticQueue() {
        this(1024);
    }

    @SuppressWarnings("unchecked")
    public StaticQueue(int initialCapacity) {
        this.capacity = initialCapacity;

        this.queue = (T[]) (new Object[capacity]);
    }

    public boolean hasNext() {
        return this.position < this.limit;
    }

    public T get(int index) {
        return queue[java.util.Objects.checkIndex(index, limit)];
    }

    public T poll() {
        T t = this.queue[position];
        this.position++;

        return t;
    }

    public void add(T t) {
        if (limit >= previousSize || queue[limit] != t) revision++;
        this.queue[this.limit++] = t;
    }

    /** Compare the next complete publication in place, including order and a shorter tail. */
    public void beginRewrite() {
        if (previousSize >= 0) clear();
        previousSize = limit;
        position = limit = 0;
    }

    public void finishRewrite() {
        if (limit < previousSize) revision++;
        previousSize = -1;
    }

    public long revision() {
        return revision;
    }

    public int size() {
        return this.limit;
    }

    public void clear() {
        previousSize = -1;
        revision++;
        this.position = 0;
        this.limit = 0;
    }

    public Iterator<T> iterator(boolean reverseOrder) {
        return reverseOrder ? new Iterator<>() {
            int pos = StaticQueue.this.limit - 1;
            final int limit = -1;

            @Override
            public boolean hasNext() {
                return pos > limit;
            }

            @Override
            public T next() {
                return queue[pos--];
            }
        }
                : new Iterator<>() {
            int pos = 0;
            final int limit = StaticQueue.this.limit;

            @Override
            public boolean hasNext() {
                return pos < limit;
            }

            @Override
            public T next() {
                return queue[pos++];
            }
        };
    }

    @NotNull
    @Override
    public Iterator<T> iterator() {
        return iterator(false);
    }

    @Override
    public void forEach(Consumer<? super T> action) {
        for (int i = 0; i < this.limit; ++i) {
            action.accept(this.queue[i]);
        }

    }
}
