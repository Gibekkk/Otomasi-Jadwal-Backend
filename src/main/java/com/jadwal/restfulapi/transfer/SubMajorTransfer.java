package com.jadwal.restfulapi.transfer;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.jadwal.restfulapi.dto.SubMajorDTO;
import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.SubMajor;
import com.jadwal.restfulapi.model.User;

/** Sub major hanya dikelola Prodi Admin, selalu untuk prodinya sendiri. */
@Component
public class SubMajorTransfer extends AbstractEntityTransfer {

    private static final List<ColumnSpec> COLUMNS = List.of(
            new ColumnSpec("ID", "Leave empty for new rows. Filled in by export; used to rename an existing sub major."),
            new ColumnSpec("Name", "Required. Max 50 characters. Sub majors are always saved under your own prodi."));

    @Override
    public String key() {
        return "submajor";
    }

    @Override
    public String sheetName() {
        return "Sub Majors";
    }

    @Override
    public List<ColumnSpec> columns() {
        return COLUMNS;
    }

    @Override
    public boolean canExport(User user) {
        return isProdi(user) && user.getProdiId() != null;
    }

    @Override
    public boolean canImport(User user) {
        return canExport(user);
    }

    @Override
    public List<Object> exampleRow(User user) {
        return List.of(TransferValues.EXAMPLE_MARKER, "Full-Stack Design");
    }

    @Override
    @Transactional(readOnly = true)
    public List<List<Object>> exportRows(User user) {
        return categoryService.findAllSubMajorsByCategory(user.getProdiId()).stream()
                .sorted(Comparator.comparing(SubMajor::getName, String.CASE_INSENSITIVE_ORDER))
                .map(s -> List.<Object>of(s.getId(), s.getName()))
                .toList();
    }

    @Override
    @Transactional
    public ImportResult importRows(User user, TabularData data) {
        Category prodi = user.getProdiId();
        NaturalKeyIndex<SubMajor> index = new NaturalKeyIndex<>("Sub Major",
                categoryService.findAllSubMajorsByCategory(prodi), SubMajor::getId, SubMajor::getName);
        DuplicateGuard targets = new DuplicateGuard();
        DuplicateGuard names = new DuplicateGuard();

        return execute(data, List.of("Name"), row -> {
            String name = requireName(row, 50);
            Optional<SubMajor> existing = index.resolve(row.get("ID"), name);
            if (index.isNameTakenByOther(name, existing.orElse(null)))
                throw new IllegalArgumentException("Name \"" + name + "\" Already Exist");
            existing.ifPresent(s -> targets.check(s.getId(), row.rowNumber(), "Sub Major \"" + s.getName() + "\""));
            names.check(TransferValues.norm(name), row.rowNumber(), "Name \"" + name + "\"");

            SubMajorDTO dto = new SubMajorDTO(name);
            dto.checkDTO();
            if (existing.isPresent())
                return Plan.update(() -> categoryService.editSubMajor(existing.get(), dto, prodi, user));
            return Plan.create(() -> categoryService.createSubMajor(dto, prodi, user));
        });
    }
}
