package com.jadwal.restfulapi.transfer;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.jadwal.restfulapi.dto.RoomDTO;
import com.jadwal.restfulapi.model.LabGroup;
import com.jadwal.restfulapi.model.Room;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.service.RoomService;

@Component
public class RoomTransfer extends AbstractEntityTransfer {

    private static final List<ColumnSpec> COLUMNS = List.of(
            new ColumnSpec("ID", "Leave empty for new rows. Filled in by export; used to rename an existing room."),
            new ColumnSpec("Name", "Required. Max 50 characters. A row whose name already exists updates that room."),
            new ColumnSpec("Capacity", "Whole number, at least 5. Required for new rooms; empty keeps the current value."),
            new ColumnSpec("Lab Type", "Name of a lab from the Lab tab, or empty / - for a regular (non-lab) room."));

    @Autowired
    private RoomService roomService;

    @Override
    public String key() {
        return "room";
    }

    @Override
    public String sheetName() {
        return "Rooms";
    }

    @Override
    public List<ColumnSpec> columns() {
        return COLUMNS;
    }

    @Override
    public boolean canExport(User user) {
        return user != null; // GET /room terbuka untuk semua user yang login
    }

    @Override
    public boolean canImport(User user) {
        return isSuper(user) || isPm(user);
    }

    @Override
    public List<Object> exampleRow(User user) {
        // Ruang lab: Lab Type = nama lab dari tab Lab. Ruang biasa: kosongkan atau isi "-".
        return List.of(TransferValues.EXAMPLE_MARKER, "Lab 302", 40, "Computer Lab");
    }

    @Override
    @Transactional(readOnly = true)
    public List<List<Object>> exportRows(User user) {
        return roomService.findAllRoom().stream()
                .sorted(Comparator.comparing(Room::getName, String.CASE_INSENSITIVE_ORDER))
                .map(r -> List.<Object>of(r.getId(), r.getName(), r.getCapacity(),
                        Optional.ofNullable(r.getLabGroupId()).map(LabGroup::getName).orElse("")))
                .toList();
    }

    @Override
    @Transactional
    public ImportResult importRows(User user, TabularData data) {
        NaturalKeyIndex<Room> index = new NaturalKeyIndex<>("Room", roomService.findAllRoom(), Room::getId,
                Room::getName);
        Map<String, LabGroup> labs = roomService.findAllLabGroup().stream()
                .collect(Collectors.toMap(l -> TransferValues.norm(l.getName()), l -> l, (a, b) -> a));
        boolean hasLabColumn = data.hasColumn("Lab Type");
        DuplicateGuard targets = new DuplicateGuard();
        DuplicateGuard names = new DuplicateGuard();

        return execute(data, List.of("Name"), row -> {
            String name = requireName(row, 50);
            Optional<Room> existing = index.resolve(row.get("ID"), name);
            if (index.isNameTakenByOther(name, existing.orElse(null)))
                throw new IllegalArgumentException("Name \"" + name + "\" Already Exist");
            existing.ifPresent(r -> targets.check(r.getId(), row.rowNumber(), "Room \"" + r.getName() + "\""));
            names.check(TransferValues.norm(name), row.rowNumber(), "Name \"" + name + "\"");

            Integer capacity = TransferValues.parseInt(row.get("Capacity"), "Capacity");
            if (capacity == null) {
                if (existing.isEmpty())
                    throw new IllegalArgumentException("Capacity Cannot Be Empty For A New Room");
                capacity = existing.get().getCapacity();
            }

            String labGroupId;
            if (hasLabColumn) {
                String labName = TransferValues.blankIfDash(row.get("Lab Type"));
                if (labName == null) {
                    labGroupId = null;
                } else {
                    LabGroup lab = labs.get(TransferValues.norm(labName));
                    if (lab == null)
                        throw new IllegalArgumentException("Lab Type \"" + labName + "\" Not Found");
                    labGroupId = lab.getId();
                }
            } else {
                labGroupId = existing.map(Room::getLabGroupId).map(LabGroup::getId).orElse(null);
            }

            RoomDTO dto = new RoomDTO(name, labGroupId, capacity);
            dto.checkDTO();
            if (existing.isPresent())
                return Plan.update(() -> roomService.editRoom(existing.get(), dto, user));
            return Plan.create(() -> roomService.createRoom(dto, user));
        });
    }
}
