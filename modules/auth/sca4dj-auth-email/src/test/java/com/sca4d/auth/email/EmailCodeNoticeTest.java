package com.sca4d.auth.email;

import static org.assertj.core.api.Assertions.assertThat;

import com.sca4d.core.api.name.NameFormat;
import org.junit.jupiter.api.Test;

/** 验证 Email Code 通知的类型编码，它同时是通知模板绑定的持久化键。 */
class EmailCodeNoticeTest {

    @Test
    void usesDocumentedNotificationTypeCode() {
        assertThat(EmailCodeNotice.TYPE.code().format(NameFormat.SLASH)).isEqualTo("AUTHENTICATION/EMAIL/CODE");
    }
}
