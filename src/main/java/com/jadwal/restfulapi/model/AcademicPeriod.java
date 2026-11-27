package com.jadwal.restfulapi.model;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Tahun ajaran + semester yang boleh dipilih saat generate timeline
 * (dikelola Super Admin & BAA). academicYear = tahun awal, mis. 2026 untuk
 * 2026/2027. TimelineGeneration menyimpan salinan nilainya sendiri, jadi
 * mengubah / menghapus periode tidak mengubah riwayat generate.
 */
@Getter
@Setter
@Entity
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "academic_periods")
public class AcademicPeriod {
    @Id
    @Column(name = "id", nullable = false)
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(name = "academic_year", nullable = false)
    private int academicYear;

    @Column(name = "is_odd", nullable = false)
    private Boolean isOdd;

    @ManyToOne
    @JoinColumn(nullable = false, name = "created_by", referencedColumnName = "id", foreignKey = @ForeignKey(name = "fk_academic_period_created_by"))
    private User createdBy;

    @ManyToOne
    @JoinColumn(nullable = false, name = "edited_by", referencedColumnName = "id", foreignKey = @ForeignKey(name = "fk_academic_period_edited_by"))
    private User editedBy;

    @Column(name = "deleted_at", nullable = true)
    private LocalDateTime deletedAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /** Contoh: "2026/2027 Odd". */
    public String getLabel() {
        return academicYear + "/" + (academicYear + 1) + " " + getSemester();
    }

    public String getSemester() {
        return Boolean.TRUE.equals(isOdd) ? "Odd" : "Even";
    }
}
