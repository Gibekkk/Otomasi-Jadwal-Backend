package com.jadwal.restfulapi.transfer;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.jadwal.restfulapi.dto.SpecializationDTO;
import com.jadwal.restfulapi.model.Specialization;
import com.jadwal.restfulapi.model.User;

@Component
public class SpecializationTransfer extends AbstractEntityTransfer {

    private static final List<ColumnSpec> COLUMNS = List.of(
            new ColumnSpec("ID", "Leave empty for new rows. Filled in by export; used to rename an existing specialization."),
            new ColumnSpec("Name", "Required. Max 50 characters. A row whose name already exists updates that specialization."));

    @Override
    public String key() {
        return "specialization";
    }

    @Override
    public String sheetName() {
        return "Specializations";
    }

    @Override
    public List<ColumnSpec> columns() {
        return COLUMNS;
    }

    @Override
    public boolean canExport(User user) {
        return isSuper(user) || isBaa(user) || isProdi(user) || isPm(user) || isNtHum(user);
    }

    @Override
    public boolean canImport(User user) {
        return isSuper(user) || isBaa(user) || isProdi(user) || isNtHum(user);
    }

    @Override
    public List<Object> exampleRow(User user) {
        return List.of(TransferValues.EXAMPLE_MARKER, "Web Development");
    }

    @Override
    @Transactional(readOnly = true)
    public List<List<Object>> exportRows(User user) {
        return specializationService.findAllSpecialization().stream()
                .sorted(Comparator.comparing(Specialization::getName, String.CASE_INSENSITIVE_ORDER))
                .map(s -> List.<Object>of(s.getId(), s.getName()))
                .toList();
    }

    @Override
    @Transactional
    public ImportResult importRows(User user, TabularData data) {
        NaturalKeyIndex<Specialization> index = new NaturalKeyIndex<>("Specialization",
                specializationService.findAllSpecialization(), Specialization::getId, Specialization::getName);
        DuplicateGuard targets = new DuplicateGuard();
        DuplicateGuard names = new DuplicateGuard();

        return execute(data, List.of("Name"), row -> {
            String name = requireName(row, 50);
            Optional<Specialization> existing = index.resolve(row.get("ID"), name);
            if (index.isNameTakenByOther(name, existing.orElse(null)))
                throw new IllegalArgumentException("Name \"" + name + "\" Already Exist");
            existing.ifPresent(s -> targets.check(s.getId(), row.rowNumber(), "Specialization \"" + s.getName() + "\""));
            names.check(TransferValues.norm(name), row.rowNumber(), "Name \"" + name + "\"");

            SpecializationDTO dto = new SpecializationDTO(name);
            dto.checkDTO();
            if (existing.isPresent())
                return Plan.update(() -> specializationService.editSpecialization(existing.get(), dto, user));
            return Plan.create(() -> specializationService.createSpecialization(dto, user));
        });
    }
}
