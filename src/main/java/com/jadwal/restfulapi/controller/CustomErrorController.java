package com.jadwal.restfulapi.controller;


import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.jadwal.restfulapi.annotation.NoAuth;
import com.jadwal.restfulapi.annotation.ErrorExample;
import com.jadwal.restfulapi.util.ErrorMessage;
import com.jadwal.restfulapi.util.HTTPCode;
import org.springframework.http.MediaType;

@NoAuth
@RestController
public class CustomErrorController implements ErrorController {

    @ErrorExample(code = "404", name = "route-not-found", message = "Route Not Found")
    @ErrorExample(code = "405", name = "method-not-allowed", message = "Method For This Route Is Incorrect")
    @ErrorExample(code = "500", name = "unexpected", message = "Unknown Error Occurred Outside Main API")
    @RequestMapping("/error")
    public ResponseEntity<Object> handleError(HttpServletRequest request) {
        // Status yang tidak dikenal HTTPCode (mis. 413 upload terlalu besar) dulu membuat error page ini
        // sendiri melempar exception, sehingga client menerima halaman non-JSON.
        Object statusAttribute = request.getAttribute("jakarta.servlet.error.status_code");
        int statusCode = statusAttribute instanceof Integer code ? code : 500;
        HTTPCode httpCode;
        try {
            httpCode = HTTPCode.fromCode(statusCode);
        } catch (IllegalArgumentException e) {
            httpCode = statusCode >= 400 && statusCode < 500 ? HTTPCode.BAD_REQUEST : HTTPCode.INTERNAL_SERVER_ERROR;
        }
        Object data;
        if (httpCode.equals(HTTPCode.PAYLOAD_TOO_LARGE)) {
            data = new ErrorMessage(httpCode, "File Too Large (Max 10 MB)");
        } else if (httpCode.equals(HTTPCode.UNSUPPORTED_MEDIA_TYPE)) {
            data = new ErrorMessage(httpCode, "Unsupported Request Content Type");
        } else if (httpCode.equals(HTTPCode.BAD_REQUEST)) {
            data = new ErrorMessage(httpCode, "Malformed Request");
        } else if (httpCode.equals(HTTPCode.NOT_FOUND)) {
            data = new ErrorMessage(httpCode, "Route Not Found");
        } else if (httpCode.equals(HTTPCode.METHOD_NOT_ALLOWED)) {
            data = new ErrorMessage(httpCode, "Method For This Route Is Incorrect");
        } else {
            data = new ErrorMessage(httpCode, "Unknown Error Occurred Outside Main API");
        }

        return ResponseEntity
                .status(httpCode.getStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .body(data);
    }
}