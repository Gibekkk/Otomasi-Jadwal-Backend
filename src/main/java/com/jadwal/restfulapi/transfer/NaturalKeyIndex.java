package com.jadwal.restfulapi.transfer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * Mencari data yang sudah ada untuk satu baris import: lewat kolom ID bila diisi,
 * kalau tidak lewat nama (tanpa peduli huruf besar). Tidak ketemu = data baru.
 */
public class NaturalKeyIndex<T> {

    private final String label;
    private final Function<T, String> idOf;
    private final Map<String, T> byId = new HashMap<>();
    private final Map<String, List<T>> byName = new HashMap<>();

    public NaturalKeyIndex(String label, Collection<T> items, Function<T, String> idOf, Function<T, String> nameOf) {
        this.label = label;
        this.idOf = idOf;
        for (T item : items) {
            byId.put(idOf.apply(item), item);
            byName.computeIfAbsent(TransferValues.norm(nameOf.apply(item)), k -> new ArrayList<>()).add(item);
        }
    }

    public Optional<T> resolve(String id, String name) {
        if (id != null) {
            T item = byId.get(id.trim());
            if (item == null)
                throw new IllegalArgumentException(label + " ID \"" + id + "\" Not Found"
                        + " (Clear The ID Column To Create A New " + label + ")");
            return Optional.of(item);
        }
        List<T> matches = byName.getOrDefault(TransferValues.norm(name), List.of());
        if (matches.size() > 1)
            throw new IllegalArgumentException("There Are " + matches.size() + " " + label + "s Named \"" + name
                    + "\", Fill In The ID Column To Choose One");
        return matches.stream().findFirst();
    }

    /** Apakah nama sudah dipakai data lain (selain {@code self}, boleh null untuk data baru). */
    public boolean isNameTakenByOther(String name, T self) {
        return byName.getOrDefault(TransferValues.norm(name), List.of()).stream()
                .anyMatch(item -> self == null || !idOf.apply(item).equals(idOf.apply(self)));
    }
}
