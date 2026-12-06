package com.sca4d.storage.file.scene;

import static com.sca4d.storage.file.scene.FileSceneTestSupport.callOf;
import static com.sca4d.storage.file.scene.FileSceneTestSupport.fileOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.sca4d.core.api.call.Call;
import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.permission.Action;
import com.sca4d.core.api.permission.Permission;
import com.sca4d.core.api.resource.Resource;
import com.sca4d.core.api.storage.FileErrorCode;
import com.sca4d.core.api.storage.FileService;
import com.sca4d.core.api.storage.StoredFile;
import com.sca4d.storage.file.scene.FileSceneTestSupport.ConfigurableRule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

/** 验证文件权限策略按场景规则放行读取，写入只允许上传者，读取被拒绝时统一隐藏文件。 */
class FileScenePermissionPolicyTest {

    private final FileService files = mock(FileService.class);

    private final FileScenePermissionPolicy policy = new FileScenePermissionPolicy(
            files,
            new FileSceneRegistry(
                    List.of(new ConfigurableRule("avatar", true), new ConfigurableRule("secret", false))));

    private static Permission permission(long fileId, Action action) {
        return new Permission(new Resource.Ref(StoredFile.RESOURCE_TYPE, Long.toString(fileId)), action);
    }

    @Test
    @DisplayName("只认领文件资源")
    void supportsOnlyFileResources() {
        assertThat(policy.supports(new Resource.Ref(StoredFile.RESOURCE_TYPE, "7"))).isTrue();
        assertThat(policy.supports(new Resource.Ref(TreeCode.ofSlash("OTHER/TYPE"), "7"))).isFalse();
    }

    @Test
    @DisplayName("读取由场景规则决定，被拒绝、文件主键无效或场景没有规则时统一抛出文件不存在")
    void readDelegatesToRuleAndHidesDenials() {
        when(files.loadById(7L)).thenReturn(fileOf("avatar", 42L));
        when(files.loadById(8L)).thenReturn(fileOf("secret", 42L));
        when(files.loadById(9L)).thenReturn(fileOf("legacy", 42L));
        Call call = callOf(42L);

        assertThat(policy.decide(call, permission(7L, Action.READ)).isAllowed()).isTrue();
        for (long denied : new long[] {8L, 9L, 0L}) {
            assertThatThrownBy(() -> policy.decide(call, permission(denied, Action.READ)))
                    .isInstanceOfSatisfying(
                            BusinessException.class,
                            exception -> assertThat(exception.errorCode()).isEqualTo(FileErrorCode.NOT_FOUND));
        }
    }

    @Test
    @DisplayName("写入只允许申请上传的 Principal，其他 Principal 和其他动作被拒绝")
    void writeRequiresTheUploader() {
        when(files.loadById(7L)).thenReturn(fileOf("avatar", 42L));

        assertThat(policy.decide(callOf(42L), permission(7L, Action.WRITE)).isAllowed()).isTrue();
        assertThat(policy.decide(callOf(43L), permission(7L, Action.WRITE)).isAllowed()).isFalse();
        assertThat(policy.decide(callOf(42L), permission(7L, Action.DELETE)).isAllowed()).isFalse();
    }
}
