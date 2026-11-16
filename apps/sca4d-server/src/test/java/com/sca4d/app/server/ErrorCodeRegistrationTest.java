package com.sca4d.app.server;

import static org.assertj.core.api.Assertions.assertThat;

import com.sca4d.app.server.system.SystemDictionaryErrorCode;
import com.sca4d.core.api.error.ErrorCodeCatalog;
import com.sca4d.core.spring.error.ErrorCodeRegistrations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验证示例应用依赖的全部模块和应用自己登记的错误码枚举互不冲突。 */
class ErrorCodeRegistrationTest {

    @Test
    @DisplayName("示例应用 classpath 上登记的错误码枚举通过号段和编码校验")
    void registeredErrorCodesPassCatalogValidation() {
        var types = ErrorCodeRegistrations.load(getClass().getClassLoader());

        assertThat(types).contains(SystemDictionaryErrorCode.class);
        ErrorCodeCatalog catalog = new ErrorCodeCatalog(types);
        assertThat(catalog.loadByCode("4000")).isSameAs(SystemDictionaryErrorCode.DICTIONARY_KEY_EXISTS);
    }
}
