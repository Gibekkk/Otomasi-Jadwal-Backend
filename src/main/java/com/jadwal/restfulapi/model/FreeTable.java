package com.jadwal.restfulapi.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "free_tables")
public class FreeTable {
    @Id
    @Column(name = "id", nullable = false)
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(name = "is_generating", nullable = false)
    private Boolean isGenerating;

    @OneToOne
    @JoinColumn(nullable = true, name = "timeline_generation_id", referencedColumnName = "id", foreignKey = @ForeignKey(name = "fk_timeline_generation_id"))
    private TimelineGeneration timelineGenerationId;

    @Column(name = "secret_key", nullable = true, length = 255)
    private String secretKey;

    // Timeline yang aktif SEBELUM generate terakhir dimulai. Dipakai untuk
    // tetap menampilkan timeline lama selama generate berjalan, dan untuk
    // mengembalikannya kalau generate gagal / tidak menghasilkan jadwal.
    // Di-null-kan lagi begitu generate selesai.
    @ManyToOne
    @JoinColumn(nullable = true, name = "previous_timeline_generation_id", referencedColumnName = "id", foreignKey = @ForeignKey(name = "fk_free_table_previous_timeline_generation_id"))
    private TimelineGeneration previousTimelineGenerationId;

}
