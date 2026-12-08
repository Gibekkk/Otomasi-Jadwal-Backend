package com.jadwal.restfulapi.dto;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.jadwal.restfulapi.model.enums.Day;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Body POST / PUT /blockedTime. days = nama hari ("Monday".."Friday", huruf
 * besar/kecil bebas); jam = rentang slot startScheduleId..endScheduleId
 * (inklusif). Urutan & keberadaan slot dicek di BlockedTimeService.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class BlockedTimeDTO {
    public static final int MAX_NAME_LENGTH = 50;

    private String name;
    private List<String> days;
    private String startScheduleId;
    private String endScheduleId;

    public void checkDTO() {
        trim();
        if (this.name == null)
            throw new IllegalArgumentException("Name Cannot Be NULL");
        if (this.name.length() > MAX_NAME_LENGTH)
            throw new IllegalArgumentException("Name Cannot Be Longer Than " + MAX_NAME_LENGTH + " Characters");
        if (this.days == null || this.days.isEmpty())
            throw new IllegalArgumentException("Days Cannot Be Empty");
        for (String day : this.days) {
            if (day == null)
                throw new IllegalArgumentException("Day Cannot Be NULL");
            if (!Day.checkExist(day))
                throw new IllegalArgumentException("Invalid Day: " + day);
        }
        if (this.startScheduleId == null)
            throw new IllegalArgumentException("Start Schedule ID Cannot Be NULL");
        if (this.endScheduleId == null)
            throw new IllegalArgumentException("End Schedule ID Cannot Be NULL");
    }

    /** Hari unik, urut Senin..Jumat. Panggil setelah checkDTO(). */
    public Set<Day> toDays() {
        Set<Day> result = EnumSet.noneOf(Day.class);
        for (String day : this.days)
            result.add(Day.fromString(day));
        return result;
    }

    public void trim() {
        this.name = clean(this.name);
        this.startScheduleId = clean(this.startScheduleId);
        this.endScheduleId = clean(this.endScheduleId);
        if (this.days != null) {
            List<String> cleaned = new ArrayList<>();
            for (String day : this.days)
                cleaned.add(clean(day));
            this.days = cleaned;
        }
    }

    private static String clean(String value) {
        return Optional.ofNullable(value).map(String::trim).filter(s -> !s.isBlank()).orElse(null);
    }
}
