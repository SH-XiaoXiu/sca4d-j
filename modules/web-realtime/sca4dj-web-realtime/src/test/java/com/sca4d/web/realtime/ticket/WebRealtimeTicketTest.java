package com.sca4d.web.realtime.ticket;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.mock.http.MockHttpOutputMessage;

import java.time.Instant;

/** 验证一次性票据能够作为 JSON HTTP 响应输出给浏览器。 */
class WebRealtimeTicketTest {

    @Test
    void writesTicketValueAndExpiryAsJsonResponse() throws Exception {
        MappingJackson2HttpMessageConverter converter = new MappingJackson2HttpMessageConverter();
        converter.getObjectMapper().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        assertThat(converter.canWrite(WebRealtimeTicket.class, MediaType.APPLICATION_JSON)).isTrue();

        Instant expiresAt = Instant.parse("2026-01-01T00:00:10Z");
        MockHttpOutputMessage response = new MockHttpOutputMessage();
        converter.write(new WebRealtimeTicket("test-ticket", expiresAt), MediaType.APPLICATION_JSON, response);

        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        JsonNode json = converter.getObjectMapper().readTree(response.getBodyAsBytes());
        assertThat(json.size()).isEqualTo(2);
        assertThat(json.path("value").asText()).isEqualTo("test-ticket");
        assertThat(json.path("expiresAt").asText()).isEqualTo(expiresAt.toString());
    }
}
