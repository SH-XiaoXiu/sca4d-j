package com.sca4d.auth.password.config;

import com.sca4d.core.api.identity.RealmKey;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/** 配置 Password 用户名认证域和本地初始账号凭据。 */
@ConfigurationProperties("sca4dj.auth.password")
public class PasswordProperties {

    private final Bootstrap bootstrap = new Bootstrap();

    private String accountRealm = "PLATFORM";

    private List<String> loginRealms = List.of();

    private List<String> loginIdentifierTypes = List.of("USERNAME");

    public PasswordProperties() {
    }

    /**
     * 是否在启动时初始化密码凭据。
     *
     * @return 启动时初始化密码凭据时为 {@code true}
     */
    public boolean isBootstrapEnabled() {
        return bootstrap.enabled;
    }

    /**
     * 设置是否在启动时初始化密码凭据。
     *
     * @param bootstrapEnabled 启动时是否初始化密码凭据
     */
    public void setBootstrapEnabled(boolean bootstrapEnabled) {
        bootstrap.enabled = bootstrapEnabled;
    }

    /**
     * 用户名登录和 bootstrap 查找 Account 使用的认证域。
     *
     * @return 认证域，默认为 {@code PLATFORM}
     */
    public String getAccountRealm() {
        return accountRealm;
    }

    /**
     * 设置用户名登录和 bootstrap 查找 Account 使用的认证域。
     *
     * @param accountRealm 符合 {@link RealmKey} 格式的认证域
     */
    public void setAccountRealm(String accountRealm) {
        this.accountRealm = new RealmKey(accountRealm).value();
    }

    /**
     * 密码登录查找 Account 的认证域，未配置时只使用 {@link #getAccountRealm()}。
     *
     * <p>一个应用有多个认证域都要用密码登录时配置多个，例如管理端账号用用户名、App 账号用邮箱或手机号。
     * 同一个输入在不同认证域命中不同 Account 时按歧义拒绝登录。
     *
     * @return 不重复的认证域，未配置时为空
     */
    public List<String> getLoginRealms() {
        return loginRealms;
    }

    /**
     * 设置密码登录查找 Account 的认证域。
     *
     * @param loginRealms 不重复且符合 {@link RealmKey} 格式的认证域，空列表表示只使用 account-realm
     */
    public void setLoginRealms(List<String> loginRealms) {
        List<String> checked = Objects.requireNonNull(loginRealms, "Password 登录认证域不能为空")
                .stream()
                .map(value -> new RealmKey(Objects.requireNonNull(value, "Password 登录认证域不能包含 null")).value())
                .toList();
        if (new LinkedHashSet<>(checked).size() != checked.size()) {
            throw new IllegalArgumentException("Password 登录认证域不能重复");
        }
        this.loginRealms = List.copyOf(checked);
    }

    /**
     * 密码登录实际使用的认证域：配置了 login-realms 时使用它，否则使用 account-realm。
     *
     * @return 至少一个认证域
     */
    public List<String> effectiveLoginRealms() {
        return loginRealms.isEmpty() ? List.of(accountRealm) : loginRealms;
    }

    /**
     * Password 登录依次尝试的开放标识类型。
     *
     * @return 至少包含一个且不重复的稳定类型值
     */
    public List<String> getLoginIdentifierTypes() {
        return loginIdentifierTypes;
    }

    /**
     * 设置 Password 登录使用的开放标识类型。
     *
     * @param loginIdentifierTypes 至少一个非空白且不重复的稳定类型值
     */
    public void setLoginIdentifierTypes(List<String> loginIdentifierTypes) {
        List<String> checked = Objects.requireNonNull(loginIdentifierTypes, "Password 登录标识类型不能为空")
                .stream()
                .map(value -> Objects.requireNonNull(value, "Password 登录标识类型不能包含 null").trim())
                .toList();
        if (checked.isEmpty() || checked.stream().anyMatch(String::isBlank)) {
            throw new IllegalArgumentException("Password 至少需要一个非空白登录标识类型");
        }
        if (new LinkedHashSet<>(checked).size() != checked.size()) {
            throw new IllegalArgumentException("Password 登录标识类型不能重复");
        }
        this.loginIdentifierTypes = List.copyOf(checked);
    }

    /**
     * bootstrap 账号用户名。
     *
     * @return bootstrap 账号用户名
     */
    public String getBootstrapUsername() {
        return bootstrap.username;
    }

    /**
     * 设置 bootstrap 账号用户名。
     *
     * @param bootstrapUsername bootstrap 账号用户名
     */
    public void setBootstrapUsername(String bootstrapUsername) {
        bootstrap.username = bootstrapUsername;
    }

    /**
     * bootstrap 原始密码。
     *
     * @return bootstrap 原始密码；未配置时为 {@code null}
     */
    public String getBootstrapPassword() {
        return bootstrap.password;
    }

    /**
     * 设置 bootstrap 原始密码。
     *
     * @param bootstrapPassword bootstrap 原始密码，不写入日志
     */
    public void setBootstrapPassword(String bootstrapPassword) {
        bootstrap.password = bootstrapPassword;
    }

    /** @return Password bootstrap 资源配置 */
    public Bootstrap getBootstrap() {
        return bootstrap;
    }

    /** 配置初始账号密码凭据。 */
    public static class Bootstrap {

        private boolean enabled = true;

        private String username = "admin";

        private String password;

        /** @return 是否在启动时初始化密码凭据 */
        public boolean isEnabled() {
            return enabled;
        }

        /** @param enabled 是否在启动时初始化密码凭据 */
        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        /** @return bootstrap 账号用户名 */
        public String getUsername() {
            return username;
        }

        /** @param username bootstrap 账号用户名 */
        public void setUsername(String username) {
            this.username = username;
        }

        /** @return bootstrap 原始密码 */
        public String getPassword() {
            return password;
        }

        /** @param password bootstrap 原始密码 */
        public void setPassword(String password) {
            this.password = password;
        }
    }
}
