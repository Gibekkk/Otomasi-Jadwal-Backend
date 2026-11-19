package com.jadwal.restfulapi.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Body POST /timeline/stopGenerate, dikirim startgenerate-service ketika
 * generate gagal (lihat notify_generate_stopped() di app.py).
 */
@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class GenerateStopDTO {
    private String freeTableId;
    private String timelineGenerationId;
    private String secretKey;
    private String error;
}
