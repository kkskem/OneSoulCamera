package com.lingying.heying;

import java.util.ArrayDeque;

/** Records immutable states before an edit, with redo invalidated by a new edit. */
final class EditHistory<T> {
    private final int limit;
    private final ArrayDeque<T> undo = new ArrayDeque<>();
    private final ArrayDeque<T> redo = new ArrayDeque<>();

    EditHistory(int limit) {
        if (limit <= 0) throw new IllegalArgumentException("history limit");
        this.limit = limit;
    }

    void record(T previous) {
        if (undo.size() == limit) undo.removeFirst();
        undo.addLast(previous);
        redo.clear();
    }

    boolean canUndo() { return !undo.isEmpty(); }
    boolean canRedo() { return !redo.isEmpty(); }
    T undo(T current) {
        if (!canUndo()) return current;
        redo.addLast(current);
        return undo.removeLast();
    }
    T redo(T current) {
        if (!canRedo()) return current;
        undo.addLast(current);
        return redo.removeLast();
    }
}
