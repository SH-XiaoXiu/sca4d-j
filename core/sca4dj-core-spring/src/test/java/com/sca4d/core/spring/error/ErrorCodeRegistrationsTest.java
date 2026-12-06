package com.sca4d.core.spring.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.sca4d.core.api.error.CoreErrorCode;
import com.sca4d.core.api.error.ErrorCodeCatalog;
import com.sca4d.core.spring.web.HttpErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验证 classpath 上各 jar 登记的错误码枚举能汇总成通过校验的目录。 */
class ErrorCodeRegistrationsTest {

    @Test
    @DisplayName("读取全部 jar 的登记文件，汇总出的目录没有号段重叠和编码重复")
    void loadsRegistrationsFromEveryJar() {
        var types = ErrorCodeRegistrations.load(getClass().getClassLoader());

        assertThat(types).contains(CoreErrorCode.class, HttpErrorCode.class);
        ErrorCodeCatalog catalog = new ErrorCodeCatalog(types);
        assertThat(catalog.loadByCode(CoreErrorCode.values()[0].code())).isSameAs(CoreErrorCode.values()[0]);
    }
}
