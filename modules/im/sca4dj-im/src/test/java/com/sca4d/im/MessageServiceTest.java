package com.sca4d.im;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.id.IdGenerator;
import com.sca4d.core.api.message.ContentDisposition;
import com.sca4d.core.api.message.MessageContent;
import com.sca4d.core.api.webrealtime.WebRealtimePublisher;
import com.sca4d.im.config.ImProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.Collections;
import java.util.List;

/** 验证消息内容规则：文字与外部引用可以发送，内联二进制、空白文字、超长文字和过多内容项被拒绝。 */
class MessageServiceTest {

    private final ImProperties properties = new ImProperties();

    private final MessageService service = new MessageService(
            mock(ConversationRepository.class),
            mock(WebRealtimePublisher.class),
            mock(IdGenerator.class),
            Clock.systemUTC(),
            properties,
            null);

    @Test
    @DisplayName("接受文字和存储引用，拒绝内联二进制、空白、超长和过多内容")
    void checksMessageContents() {
        MessageContent text = MessageContent.text("text/plain", "你好");
        MessageContent image = MessageContent
                .reference("image/jpeg", ContentDisposition.INLINE, "storage", "42", "a.jpg");

        assertThat(service.checkedBody(List.of(text, image))).hasSize(2);
        assertInvalid(List.of());
        assertInvalid(List.of(MessageContent.attachment("application/pdf", new byte[] {1}, "a.pdf")));
        assertInvalid(List.of(MessageContent.text("text/plain", "  ")));
        assertInvalid(List.of(MessageContent.text("text/plain", "字".repeat(properties.getMaxTextLength() + 1))));
        assertInvalid(Collections.nCopies(properties.getMaxContents() + 1, text));
    }

    private void assertInvalid(List<MessageContent> body) {
        assertThatThrownBy(() -> service.checkedBody(body))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        error -> assertThat(error.errorCode()).isEqualTo(ImErrorCode.MESSAGE_INVALID));
    }
}
