package com.sca4d.im;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sca4d.core.api.name.code.TreeCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验证参与方键可以还原。 */
class PartyTest {

    @Test
    @DisplayName("参与方键还原为相同的参与方，标识中的冒号保留")
    void parsesKeys() {
        Party enterprise = new Party(TreeCode.ofSegment("ENTERPRISE"), "45");
        Party scoped = new Party(TreeCode.ofSlash("APP/ROOM"), "a:b");

        assertThat(Party.parse(Party.principal(7).key())).isEqualTo(Party.principal(7));
        assertThat(Party.parse(enterprise.key())).isEqualTo(enterprise);
        assertThat(Party.parse(scoped.key()).id()).isEqualTo("a:b");
        assertThatThrownBy(() -> Party.parse("45")).isInstanceOf(IllegalArgumentException.class);
    }
}
