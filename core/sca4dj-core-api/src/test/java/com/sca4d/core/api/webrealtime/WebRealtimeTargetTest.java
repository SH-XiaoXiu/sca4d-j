package com.sca4d.core.api.webrealtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import com.sca4d.core.api.resource.Resource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

/** 验证 `WebRealtimeTarget` 的值相等规则，调用方可以直接用集合去重。 */
class WebRealtimeTargetTest {

    @Test
    @DisplayName("种类、限定类型和标识都相同的目标相等，集合只保留一个")
    void targetsWithTheSameKeyAreEqual() {
        assertEquals(WebRealtimeTarget.topic("iot.device.1"), WebRealtimeTarget.topic("iot.device.1"));
        assertEquals(WebRealtimeTarget.account(7), WebRealtimeTarget.account(7));
        Set<WebRealtimeTarget> targets = new HashSet<>();
        targets.add(WebRealtimeTarget.topic("iot.device.1"));
        targets.add(WebRealtimeTarget.topic("iot.device.1"));
        assertEquals(1, targets.size());
        assertEquals(
                WebRealtimeTarget.topic("iot.device.1").hashCode(),
                WebRealtimeTarget.topic("iot.device.1").hashCode());
    }

    @Test
    @DisplayName("种类、限定类型或标识任一不同的目标不相等")
    void targetsWithDifferentKeysAreNotEqual() {
        assertNotEquals(WebRealtimeTarget.topic("7"), WebRealtimeTarget.account(7));
        assertNotEquals(WebRealtimeTarget.topic("a"), WebRealtimeTarget.topic("b"));
        assertNotEquals(
                WebRealtimeTarget.resource(new Resource.Ref("FILE/RESOURCE", "12")),
                WebRealtimeTarget.resource(new Resource.Ref("ACCOUNT/RESOURCE", "12")));
        assertNotEquals(WebRealtimeTarget.topic("a"), "TOPIC:a");
    }
}
