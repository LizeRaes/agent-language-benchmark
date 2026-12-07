package io.alb.crm.service;

import io.alb.crm.model.Note;
import io.alb.crm.store.MemoryStores;

import java.util.ArrayList;
import java.util.List;

public final class NoteService {
    private final List<Note> notes = new ArrayList<>();
    private final MemoryStores stores;

    public NoteService(MemoryStores stores) {
        this.stores = stores;
    }

    public void add(String id, String body) {
        stores.customer(id);
        notes.add(new Note(id, body));
    }

    public List<Note> all() {
        return List.copyOf(notes);
    }
}
