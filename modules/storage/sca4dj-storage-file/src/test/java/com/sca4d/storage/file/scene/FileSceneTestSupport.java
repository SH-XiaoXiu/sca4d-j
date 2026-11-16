package com.sca4d.storage.file.scene;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.sca4d.core.api.call.Call;
import com.sca4d.core.api.identity.Principal;
import com.sca4d.core.api.resource.Resource;
import com.sca4d.core.api.storage.FileStatus;
import com.sca4d.core.api.storage.FileUse;
import com.sca4d.core.api.storage.StoredFile;

import java.util.Optional;
import java.util.Set;

/** 场景测试共用的调用、文件和规则夹具。 */
final class FileSceneTestSupport {

    private FileSceneTestSupport() {
    }

    static Call callOf(long principalId) {
        Call call = mock(Call.class);
        Principal principal = () -> principalId;
        when(call.principal()).thenReturn(Optional.of(principal));
        return call;
    }

    static Call callWithoutPrincipal() {
        Call call = mock(Call.class);
        when(call.principal()).thenReturn(Optional.empty());
        return call;
    }

    static StoredFile fileOf(String scene, long uploaderPrincipalId) {
        return new StoredFile(
                7L,
                uploaderPrincipalId,
                new FileUse(scene, new Resource.Ref(com.sca4d.core.api.name.code.TreeCode.ofSlash("TEST/OWNER"), "1")),
                "a.png",
                "image/png",
                10L,
                FileStatus.READY);
    }

    /** 只允许 PNG、最大 100 字节、读取结果可配置的规则。 */
    static class ConfigurableRule implements FileSceneRule {

        private final String scene;

        private final boolean readable;

        ConfigurableRule(String scene, boolean readable) {
            this.scene = scene;
            this.readable = readable;
        }

        @Override
        public String scene() {
            return scene;
        }

        @Override
        public boolean appliesTo(Call call) {
            return true;
        }

        @Override
        public FileUse grant(Call call, String target) {
            return new FileUse(
                    scene,
                    new Resource.Ref(
                            com.sca4d.core.api.name.code.TreeCode.ofSlash("TEST/OWNER"),
                            target == null ? "0" : target));
        }

        @Override
        public Set<String> contentTypes() {
            return Set.of("image/png");
        }

        @Override
        public long maxBytes() {
            return 100;
        }

        @Override
        public boolean mayRead(Call call, StoredFile file) {
            return readable;
        }
    }
}
