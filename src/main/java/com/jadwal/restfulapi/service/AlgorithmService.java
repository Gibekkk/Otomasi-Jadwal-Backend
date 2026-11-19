package com.jadwal.restfulapi.service;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

/**
 * Fire-and-forget caller ke startGenerate service (Python, port 8082).
 * Method di sini @Async supaya thread yang menangani request dari frontend
 * (TimelineController#generate) langsung return, TIDAK menunggu Python
 * selesai.
 *
 * Python membalas request ini SETELAH generate selesai (atau gagal), dan
 * sebelum membalas dia sudah memanggil generateComplete / stopGenerate.
 * Hasil future ini (true = Python membalas 2xx) dipakai FreeTableService
 * sebagai jaring pengaman: kalau callback dari Python tidak pernah sampai
 * (service mati, secretKey ditolak, callback gagal), lock generate tetap
 * dilepas alih-alih menyangkut selamanya.
 */
@Service
public class AlgorithmService {

    private static final int CONNECT_TIMEOUT_MS = 5_000;
    // Generate sungguhan biasanya hitungan detik; batas ini hanya supaya
    // generator yang menggantung tidak mengunci sistem selamanya.
    private static final int READ_TIMEOUT_MS = 30 * 60 * 1000;

    private final String startGenerateUrl = "http://startgenerate-service:8082/startGenerate";

    private final RestTemplate restTemplate;

    public AlgorithmService() {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(CONNECT_TIMEOUT_MS);
        requestFactory.setReadTimeout(READ_TIMEOUT_MS);
        this.restTemplate = new RestTemplate(requestFactory);
    }

    @Async("asyncExecutor")
    public CompletableFuture<Boolean> triggerStartGenerate(String secretKey) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);

            HttpEntity<Map<String, String>> entity = new HttpEntity<>(
                    Map.of("secretKey", secretKey), headers);

            ResponseEntity<String> response = restTemplate.postForEntity(startGenerateUrl, entity, String.class);
            return CompletableFuture.completedFuture(response.getStatusCode().is2xxSuccessful());
        } catch (Exception e) {
            // RestTemplate melempar exception untuk 4xx/5xx maupun gagal
            // connect/timeout -- semuanya berarti generate tidak sukses.
            System.err.println("Failed To Fetch Algorithm (Python): " + e.getMessage());
            return CompletableFuture.completedFuture(false);
        }
    }
}
