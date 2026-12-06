package com.sca4d.storage.file.scene;

import static com.sca4d.storage.file.scene.FileSceneTestSupport.callOf;
import static com.sca4d.storage.file.scene.FileSceneTestSupport.callWithoutPrincipal;
import static com.sca4d.storage.file.scene.FileSceneTestSupport.fileOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sca4d.core.api.call.Call;
import com.sca4d.core.api.error.CoreErrorCode;
import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.identity.Principal;
import com.sca4d.core.api.storage.FileAccessUrl;
import com.sca4d.core.api.storage.FileErrorCode;
import com.sca4d.core.api.storage.FileService;
import com.sca4d.core.api.storage.FileUpload;
import com.sca4d.core.api.storage.FileUploadIntent;
import com.sca4d.storage.file.scene.FileSceneTestSupport.ConfigurableRule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** 验证场景文件服务按规则签发许可、检查类型和大小，并只在规则允许时换取读取地址。 */
class FileSceneServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-16T00:00:00Z");

    private final FileService files = mock(FileService.class);

    private final FileSceneService service = new FileSceneService(
            files,
            new FileSceneRegistry(
                    List.of(new ConfigurableRule("avatar", true), new ConfigurableRule("secret", false))));

    private FileUpload upload() {
        return new FileUpload(7L, "PUT", URI.create("https://storage.example/u"), Map.of(), NOW);
    }

    @Test
    @DisplayName("申请上传时由规则签发用途，类型规范化为小写，文件记录的上传者是当前 Principal")
    void createsUploadWithGrantedUse() {
        when(files.createUpload(any(Principal.class), any(FileUploadIntent.class))).thenReturn(upload());

        FileUpload created = service.createUpload(callOf(42L), "avatar", "9", "a.png", " IMAGE/PNG ", 10);

        assertThat(created.fileId()).isEqualTo(7L);
        ArgumentCaptor<Principal> uploader = ArgumentCaptor.forClass(Principal.class);
        ArgumentCaptor<FileUploadIntent> intent = ArgumentCaptor.forClass(FileUploadIntent.class);
        verify(files).createUpload(uploader.capture(), intent.capture());
        assertThat(uploader.getValue().principalId()).isEqualTo(42L);
        assertThat(intent.getValue().use().scene()).isEqualTo("avatar");
        assertThat(intent.getValue().use().target().id()).isEqualTo("9");
        assertThat(intent.getValue().contentType()).isEqualTo("image/png");
    }

    @Test
    @DisplayName("媒体类型不在场景范围、大小超过场景上限或不是正数时不创建文件记录")
    void rejectsContentOutsideSceneRule() {
        Call call = callOf(42L);

        for (Object[] invalid : new Object[][] {{"image/gif", 10L}, {"image/png", 101L}, {"image/png", 0L}}) {
            assertThatThrownBy(
                    () -> service.createUpload(call, "avatar", null, "a.png", (String) invalid[0], (Long) invalid[1]))
                    .isInstanceOfSatisfying(
                            BusinessException.class,
                            exception -> assertThat(exception.errorCode()).isEqualTo(FileErrorCode.INVALID));
        }
        verify(files, never()).createUpload(any(), any());
    }

    @Test
    @DisplayName("未知场景申请上传为 INVALID，调用没有选定 Principal 时按权限不足处理")
    void rejectsUnknownSceneAndMissingPrincipal() {
        assertThatThrownBy(() -> service.createUpload(callOf(42L), "missing", null, "a.png", "image/png", 10))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception -> assertThat(exception.errorCode()).isEqualTo(FileErrorCode.INVALID));
        assertThatThrownBy(() -> service.createUpload(callWithoutPrincipal(), "avatar", null, "a.png", "image/png", 10))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception -> assertThat(exception.errorCode()).isEqualTo(CoreErrorCode.PERMISSION_DENIED));
    }

    @Test
    @DisplayName("确认上传完成时把当前 Principal 交给文件服务核对申请者")
    void completesAsCurrentPrincipal() {
        when(files.completeUpload(anyLong(), any(Principal.class))).thenReturn(fileOf("avatar", 42L));

        assertThat(service.completeUpload(callOf(42L), 7L).fileId()).isEqualTo(7L);

        ArgumentCaptor<Principal> uploader = ArgumentCaptor.forClass(Principal.class);
        verify(files).completeUpload(anyLong(), uploader.capture());
        assertThat(uploader.getValue().principalId()).isEqualTo(42L);
    }

    @Test
    @DisplayName("只列出当前调用可以申请的场景")
    void listsApplicableScenesOnly() {
        FileSceneService restricted = new FileSceneService(
                files,
                new FileSceneRegistry(
                        List.of(
                                new ConfigurableRule("avatar", true),
                                new ConfigurableRule("hidden", true) {
                                    @Override
                                    public boolean appliesTo(Call call) {
                                        return false;
                                    }
                                })));

        assertThat(restricted.scenes(callOf(42L))).extracting(FileSceneRule::scene).containsExactly("avatar");
    }

    @Test
    @DisplayName("规则允许读取时换取读取地址，规则拒绝或场景没有规则时统一为文件不存在")
    void readsOnlyWhenRuleAllows() {
        FileAccessUrl url = mock(FileAccessUrl.class);
        when(files.loadById(7L)).thenReturn(fileOf("avatar", 42L));
        when(files.loadById(8L)).thenReturn(fileOf("secret", 42L));
        when(files.loadById(9L)).thenReturn(fileOf("legacy", 42L));
        when(files.createAccessUrls(List.of(7L))).thenReturn(List.of(url));

        assertThat(service.access(callOf(42L), 7L)).isSameAs(url);
        for (long denied : new long[] {8L, 9L}) {
            assertThatThrownBy(() -> service.access(callOf(42L), denied))
                    .isInstanceOfSatisfying(
                            BusinessException.class,
                            exception -> assertThat(exception.errorCode()).isEqualTo(FileErrorCode.NOT_FOUND));
        }
        verify(files, never()).createAccessUrls(List.of(8L));
    }
}
