package com.jadwal.restfulapi.transfer;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.jadwal.restfulapi.dto.LabGroupDTO;
import com.jadwal.restfulapi.model.LabGroup;
import com.jadwal.restfulapi.model.LabSpecialization;
import com.jadwal.restfulapi.model.Specialization;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.service.RoomService;

@Component
public class LabTransfer extends AbstractEntityTransfer {

    private static final List<ColumnSpec> COLUMNS = List.of(
            new ColumnSpec("ID", "Leave empty for new rows. Filled in by export; used to rename an existing lab."),
            new ColumnSpec("Name", "Required. Max 50 characters. A row whose name already exists updates that lab."),
            new ColumnSpec("Specializations", "Specialization names, e.g. \"Web Development; Software Engineering\". "
                    + TransferValues.LIST_GUIDE + " Empty = none."));

    @Autowired
    private RoomService roomService;

    @Override
    public String key() {
        return "lab";
    }

    @Override
    public String sheetName() {
        return "Labs";
    }

    @Override
    public List<ColumnSpec> columns() {
        return COLUMNS;
    }

    @Override
    public boolean canExport(User user) {
        return isSuper(user) || isPm(user) || isBaa(user);
    }

    @Override
    public boolean canImport(User user) {
        // Sama dengan POST/PUT /lab.
        return isSuper(user) || isBaa(user);
    }

    @Override
    public List<Object> exampleRow(User user) {
        return List.of(TransferValues.EXAMPLE_MARKER, "Computer Lab", "Programming Fundamentals; Web Development");
    }

    @Override
    @Transactional(readOnly = true)
    public List<List<Object>> exportRows(User user) {
        return roomService.findAllLabGroup().stream()
                .sorted(Comparator.comparing(LabGroup::getName, String.CASE_INSENSITIVE_ORDER))
                .map(l -> List.<Object>of(l.getId(), l.getName(), TransferValues.joinList(specializationNames(l))))
                .toList();
    }

    private static List<String> specializationNames(LabGroup lab) {
        return lab.getLabSpecializations().stream()
                .map(LabSpecialization::getSpecializationId)
                .filter(s -> s != null && s.getDeletedAt() == null)
                .map(Specialization::getName)
                .toList();
    }

    @Override
    @Transactional
    public ImportResult importRows(User user, TabularData data) {
        NaturalKeyIndex<LabGroup> index = new NaturalKeyIndex<>("Lab", roomService.findAllLabGroup(),
                LabGroup::getId, LabGroup::getName);
        Map<String, Specialization> specializations = specializationsByName();
        boolean hasSpecColumn = data.hasColumn("Specializations");
        DuplicateGuard targets = new DuplicateGuard();
        DuplicateGuard names = new DuplicateGuard();

        return execute(data, List.of("Name"), row -> {
            String name = requireName(row, 50);
            Optional<LabGroup> existing = index.resolve(row.get("ID"), name);
            if (index.isNameTakenByOther(name, existing.orElse(null)))
                throw new IllegalArgumentException("Name \"" + name + "\" Already Exist");
            existing.ifPresent(l -> targets.check(l.getId(), row.rowNumber(), "Lab \"" + l.getName() + "\""));
            names.check(TransferValues.norm(name), row.rowNumber(), "Name \"" + name + "\"");

            List<String> specializationIds = hasSpecColumn
                    ? resolveSpecializationIds(specializations, row.get("Specializations"))
                    : existing.map(l -> l.getLabSpecializations().stream()
                            .map(LabSpecialization::getSpecializationId)
                            .filter(s -> s != null && s.getDeletedAt() == null)
                            .map(Specialization::getId).toList())
                            .orElse(List.of());

            LabGroupDTO dto = new LabGroupDTO(name, specializationIds);
            dto.checkDTO();
            return existing.isPresent()
                    ? Plan.update(() -> roomService.editLabGroup(existing.get(), dto, user,
                            specializationService.findAllSpecializationById(specializationIds)))
                    : Plan.create(() -> roomService.createLabGroup(dto, user,
                            specializationService.findAllSpecializationById(specializationIds)));
        });
    }
}
