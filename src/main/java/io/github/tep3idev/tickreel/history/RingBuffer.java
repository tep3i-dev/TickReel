package io.github.tep3idev.tickreel.history;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 容量つきの履歴と、いまの位置（カーソル）。Minecraft に依らない。
 *
 * 要素は古い順に並び、カーソルは 0〜size。cursor = size が先端（いちばん新しい側）で、
 * 戻すとカーソルだけが後ろへ動き（{@link #stepBack}）、要素は消えない。カーソルより後ろ（未来）の要素は
 * なぞって進む（{@link #stepForward}）ときに使う。カーソルが先端でないまま {@link #add} すると、未来を捨ててから足す（分岐）。
 * いっぱいになったら一番古いものから捨てる。
 */
public final class RingBuffer<T> implements Iterable<T> {
	private final ArrayList<T> items = new ArrayList<>();
	private int cursor;
	private int capacity;

	public RingBuffer(int capacity) {
		this.capacity = Math.max(1, capacity);
	}

	public int size() {
		return items.size();
	}

	public int capacity() {
		return capacity;
	}

	public boolean isEmpty() {
		return items.isEmpty();
	}

	/** いまの位置（0〜size）。先端なら size。 */
	public int cursor() {
		return cursor;
	}

	/** カーソルが先端（未来の要素が無い）にあるか。 */
	public boolean atTip() {
		return cursor == items.size();
	}

	/** カーソルより未来（なぞって進める）の要素の数。 */
	public int future() {
		return items.size() - cursor;
	}

	/**
	 * 末尾（新しい側）に足してカーソルを先端にする。カーソルが先端でなければ、先に未来を捨てる。
	 * 容量を超えたら捨てた一番古い要素を返す（捨てていなければ null）。
	 */
	public T add(T item) {
		truncateFuture();
		items.add(item);
		cursor = items.size();
		if (items.size() > capacity) {
			cursor--;
			return items.remove(0);
		}
		return null;
	}

	/** カーソルを 1 つ戻して、そこにある要素（戻すときに「前」を当てる frame）を返す。これ以上戻せなければ null。 */
	public T stepBack() {
		if (cursor == 0) {
			return null;
		}
		cursor--;
		return items.get(cursor);
	}

	/** カーソルの位置の要素（なぞって進むときに「後」を当てる frame）を返してカーソルを 1 つ進める。先端なら null。 */
	public T stepForward() {
		if (cursor >= items.size()) {
			return null;
		}
		return items.get(cursor++);
	}

	/** カーソルより未来の要素を捨てて、古い順に返す（カーソルは先端になる）。 */
	public List<T> truncateFuture() {
		List<T> tail = items.subList(cursor, items.size());
		List<T> removed = new ArrayList<>(tail);
		tail.clear();
		return removed;
	}

	/** 一番古い要素を取り出す（なければ null）。カーソルは 1 つ後ろへ（0 のまま動かない）。 */
	public T removeFirst() {
		if (items.isEmpty()) {
			return null;
		}
		if (cursor > 0) {
			cursor--;
		}
		return items.remove(0);
	}

	/** 古い側から数えて index 番目（0 が一番古い。未来の要素も含む）。 */
	public T get(int index) {
		return items.get(index);
	}

	public T peekFirst() {
		return items.isEmpty() ? null : items.get(0);
	}

	/** 一番新しい（先端の）要素。未来の要素も含む。 */
	public T peekLast() {
		return items.isEmpty() ? null : items.get(items.size() - 1);
	}

	/**
	 * 容量を変える。小さくしたときは古い側から捨てる。ただしカーソルの位置を保つため、カーソルが 0 になったら
	 * 先端（未来）の側から捨てる。捨てたものをすべて返す（順序は不問）。
	 */
	public List<T> setCapacity(int newCapacity) {
		capacity = Math.max(1, newCapacity);
		List<T> removed = new ArrayList<>();
		while (items.size() > capacity) {
			if (cursor > 0) {
				cursor--;
				removed.add(items.remove(0));
			} else {
				removed.add(items.remove(items.size() - 1));
			}
		}
		return removed;
	}

	public void clear() {
		items.clear();
		cursor = 0;
	}

	/** 古い順（未来の要素も含む）。 */
	@Override
	public Iterator<T> iterator() {
		return items.iterator();
	}
}
