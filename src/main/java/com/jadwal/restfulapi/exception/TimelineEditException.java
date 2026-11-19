package com.jadwal.restfulapi.exception;

import com.jadwal.restfulapi.util.HTTPCode;

import lombok.Getter;

/**
 * Dilempar oleh TimelineService ketika permintaan edit / merge / split
 * timeline tidak valid. Membawa HTTPCode supaya controller bisa membalas
 * 400 / 404 yang tepat, bukan 500 generik.
 */
@Getter
public class TimelineEditException extends RuntimeException {

    private final HTTPCode httpCode;

    public TimelineEditException(HTTPCode httpCode, String message) {
        super(message);
        this.httpCode = httpCode;
    }

    public static TimelineEditException badRequest(String message) {
        return new TimelineEditException(HTTPCode.BAD_REQUEST, message);
    }

    public static TimelineEditException notFound(String message) {
        return new TimelineEditException(HTTPCode.NOT_FOUND, message);
    }

    public static TimelineEditException conflict(String message) {
        return new TimelineEditException(HTTPCode.CONFLICT, message);
    }
}
