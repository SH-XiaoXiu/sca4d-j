package com.sca4d.auth.federation;

/** Provider callback 传递授权结果的模式。 */
public enum FederatedCallbackMode {
    /** 通过 URL 查询参数传递 state、code 和 error。 */
    QUERY,
    /** 通过 application/x-www-form-urlencoded 表单传递 state、code 和 error。 */
    FORM_POST
}
