package com.jadwal.restfulapi.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.persistence.EntityManager;

/**
 * Dasar feature test HTTP (MockMvc) yang berjalan di dalam transaksi test
 * (di-rollback setelah tiap test).
 *
 * Setiap helper request melakukan flush + clear persistence context sebelum
 * dan sesudah request: data setup benar-benar tersimpan, request memuat entity
 * dari database (bukan dari cache test), dan assertion sesudahnya membaca
 * isi database sungguhan -- sama seperti request terpisah di production.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
public abstract class FeatureTestSupport {

    @Autowired protected MockMvc mockMvc;
    @Autowired protected TestData data;
    @Autowired protected EntityManager entityManager;

    protected final ObjectMapper objectMapper = new ObjectMapper();

    protected ResultActions getAs(String token, String url) throws Exception {
        return perform(get(url), token, null);
    }

    protected ResultActions postAs(String token, String url, Object body) throws Exception {
        return perform(post(url), token, body);
    }

    protected ResultActions putAs(String token, String url, Object body) throws Exception {
        return perform(put(url), token, body);
    }

    protected ResultActions patchAs(String token, String url) throws Exception {
        return perform(patch(url), token, null);
    }

    protected ResultActions deleteAs(String token, String url) throws Exception {
        return perform(delete(url), token, null);
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, String token, Object body)
            throws Exception {
        flushAndClear();
        if (token != null)
            request.header("Token", token);
        if (body != null)
            request.contentType(MediaType.APPLICATION_JSON)
                    .content(body instanceof String s ? s : objectMapper.writeValueAsString(body));
        ResultActions result = mockMvc.perform(request);
        flushAndClear();
        return result;
    }

    protected void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }
}
