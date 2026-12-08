package com.jadwal.restfulapi.model;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Set;

import com.jadwal.restfulapi.model.enums.Day;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Jam yang diblokir dari timeline (mis. ibadah, upacara, rapat dosen): pada
 * hari-hari `days`, slot dari startScheduleId sampai endScheduleId (inklusif,
 * menurut urutan jam) tidak boleh dipakai sesi kuliah. Berlaku untuk semua
 * ruangan & dosen. Dibaca generator (startgenerate-service) lewat tabel
 * blocked_times + blocked_time_days, dan dicek backend saat edit timeline.
 */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "blocked_times")
public class BlockedTime {
    @Id
    @Column(name = "id", nullable = false)
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(name = "name", nullable = false, length = 50)
    private String name;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "blocked_time_days", joinColumns = @JoinColumn(name = "blocked_time_id"),
            foreignKey = @ForeignKey(name = "fk_blocked_time_day_blocked_time_id"))
    @Enumerated(EnumType.STRING)
    // "day" reserved word di H2, sama seperti CourseSchedule.day
    @Column(name = "`day`", nullable = false)
    private Set<Day> days = EnumSet.noneOf(Day.class);

    @ManyToOne
    @JoinColumn(nullable = false, name = "start_schedule_id", referencedColumnName = "id", foreignKey = @ForeignKey(name = "fk_blocked_time_start_schedule_id"))
    private Schedule startScheduleId;

    @ManyToOne
    @JoinColumn(nullable = false, name = "end_schedule_id", referencedColumnName = "id", foreignKey = @ForeignKey(name = "fk_blocked_time_end_schedule_id"))
    private Schedule endScheduleId;

    @ManyToOne
    @JoinColumn(nullable = false, name = "created_by", referencedColumnName = "id", foreignKey = @ForeignKey(name = "fk_blocked_time_created_by"))
    private User createdBy;

    @ManyToOne
    @JoinColumn(nullable = false, name = "edited_by", referencedColumnName = "id", foreignKey = @ForeignKey(name = "fk_blocked_time_edited_by"))
    private User editedBy;

    @Column(name = "deleted_at", nullable = true)
    private LocalDateTime deletedAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
