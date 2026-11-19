package com.jadwal.restfulapi.transfer;

import java.util.List;

/** Dilempar bila ada baris yang tidak valid; import dibatalkan seluruhnya. */
public class ImportValidationException extends RuntimeException {

    private final transient List<RowError> errors;

    public ImportValidationException(List<RowError> errors) {
        super("Import Failed, Nothing Was Saved: " + errors.size()
                + (errors.size() == 1 ? " Problem Found" : " Problems Found"));
        this.errors = List.copyOf(errors);
    }

    public List<RowError> getErrors() {
        return errors;
    }
}
