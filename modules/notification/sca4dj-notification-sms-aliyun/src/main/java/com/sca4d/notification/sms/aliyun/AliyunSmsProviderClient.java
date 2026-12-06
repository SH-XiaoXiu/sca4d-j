package com.sca4d.notification.sms.aliyun;

import com.aliyun.dysmsapi20170525.Client;
import com.aliyun.dysmsapi20170525.models.QuerySendDetailsRequest;
import com.aliyun.dysmsapi20170525.models.SendSmsRequest;
import com.aliyun.teaopenapi.models.Config;
import com.aliyun.teautil.models.RuntimeOptions;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sca4d.core.api.region.ParsedPhoneNumber;
import com.sca4d.core.api.region.Region;
import com.sca4d.notification.sms.SmsDeliveryStatus;
import com.sca4d.notification.sms.SmsProvider;
import com.sca4d.notification.sms.SmsProviderBinding;
import com.sca4d.notification.sms.SmsProviderClient;
import com.sca4d.notification.sms.SmsProviderResult;
import com.sca4d.notification.sms.aliyun.exception.NotificationSmsAliyunException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/** 使用阿里云 V2 Java SDK 提交国内或账号已开通的国际 SMS 模板请求。 */
public class AliyunSmsProviderClient implements SmsProviderClient {

    private static final Logger LOG = LoggerFactory.getLogger(AliyunSmsProviderClient.class);

    /** 数据库中 Provider 记录的类型值，选中后由本客户端调用阿里云短信 API。 */
    public static final String TYPE = "ALIYUN";

    private static final Region CHINA_MAINLAND = new Region("CN");

    private final ObjectMapper objectMapper;

    private final AliyunSmsProperties properties;

    private final Map<String, Client> clients = new ConcurrentHashMap<>();

    /**
     * 保存阿里云 SMS 连接配置和 JSON 映射器；两者为空时抛出 NullPointerException。
     *
     * @param properties 阿里云 AccessKey、Endpoint 和 RegionId 配置
     * @param objectMapper 解析阿里云 SMS API 响应使用的 JSON 映射器
     */
    public AliyunSmsProviderClient(@NotNull AliyunSmsProperties properties, @NotNull ObjectMapper objectMapper) {
        this.properties = Objects.requireNonNull(properties, "阿里云 SMS 配置不能为空");
        this.objectMapper = Objects.requireNonNull(objectMapper, "ObjectMapper 不能为空");
    }

    @Override
    public @NotNull String providerType() {
        return TYPE;
    }

    @Override
    public @NotNull SmsProviderResult send(
            @NotNull SmsProvider provider,
            @NotNull SmsProviderBinding binding,
            @NotNull ParsedPhoneNumber destination,
            @NotNull Map<@NotNull String, @NotNull String> parameters) {
        SmsProvider checkedProvider = Objects.requireNonNull(provider, "SMS Provider 不能为空");
        SmsProviderBinding checkedBinding = Objects.requireNonNull(binding, "SMS Provider Binding 不能为空");
        ParsedPhoneNumber checkedDestination = Objects.requireNonNull(destination, "SMS 目的地不能为空");
        String phoneNumber = checkedDestination.value();
        String providerDestination = CHINA_MAINLAND.equals(checkedDestination.region())
                ? phoneNumber.substring(3)
                : phoneNumber;
        SendSmsRequest request = new SendSmsRequest()
                .setPhoneNumbers(providerDestination)
                .setSignName(checkedBinding.signName())
                .setTemplateCode(checkedBinding.providerTemplateCode())
                .setTemplateParam(write(parameters));
        try {
            var response = client(checkedProvider.credentialRef()).sendSmsWithOptions(request, new RuntimeOptions());
            var body = response.getBody();
            String code = body == null ? null : body.getCode();
            SmsDeliveryStatus status = "OK".equalsIgnoreCase(code)
                    ? SmsDeliveryStatus.ACCEPTED
                    : SmsDeliveryStatus.REJECTED;
            return new SmsProviderResult(
                    status,
                    body == null ? null : body.getRequestId(),
                    body == null ? null : body.getBizId(),
                    status == SmsDeliveryStatus.REJECTED ? code : null);
        } catch (Exception exception) {
            LOG.warn(
                    "阿里云 SMS 发送请求异常，投递结果未知，将由查询任务确认 | providerType={} errorType={}",
                    TYPE,
                    exception.getClass().getSimpleName(),
                    exception);
            return new SmsProviderResult(
                    SmsDeliveryStatus.UNKNOWN,
                    null,
                    null,
                    exception.getClass().getSimpleName());
        }
    }

    @Override
    public @NotNull SmsProviderResult query(
            @NotNull SmsProvider provider,
            @NotNull SmsProviderBinding binding,
            @NotNull ParsedPhoneNumber destination,
            @Nullable String requestId,
            @Nullable String bizId) {
        if (bizId == null || bizId.isBlank()) {
            return new SmsProviderResult(SmsDeliveryStatus.UNKNOWN, requestId, null, "SMS_BIZ_ID_MISSING");
        }
        String phoneNumber = Objects.requireNonNull(destination, "SMS 目的地不能为空").value();
        if (CHINA_MAINLAND.equals(destination.region())) {
            phoneNumber = phoneNumber.substring(3);
        }
        QuerySendDetailsRequest request = new QuerySendDetailsRequest()
                .setBizId(bizId)
                .setPhoneNumber(phoneNumber)
                .setSendDate(LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE))
                .setCurrentPage(1L)
                .setPageSize(1L);
        try {
            var response = client(provider.credentialRef())
                    .querySendDetailsWithOptions(request, new RuntimeOptions());
            var body = response.getBody();
            if (body == null || !"OK".equalsIgnoreCase(body.getCode())) {
                return new SmsProviderResult(
                        SmsDeliveryStatus.UNKNOWN,
                        requestId,
                        bizId,
                        body == null ? "SMS_QUERY_EMPTY" : body.getCode());
            }
            var details = body.getSmsSendDetailDTOs();
            var items = details == null ? null : details.getSmsSendDetailDTO();
            if (items == null || items.isEmpty() || items.get(0).getSendStatus() == null) {
                return new SmsProviderResult(SmsDeliveryStatus.UNKNOWN, requestId, bizId, "SMS_QUERY_PENDING");
            }
            long status = items.get(0).getSendStatus();
            if (status == 2L) {
                return new SmsProviderResult(SmsDeliveryStatus.DELIVERED, requestId, bizId, null);
            }
            if (status == 3L) {
                return new SmsProviderResult(
                        SmsDeliveryStatus.FAILED,
                        requestId,
                        bizId,
                        items.get(0).getErrCode());
            }
            return new SmsProviderResult(SmsDeliveryStatus.PENDING, requestId, bizId, null);
        } catch (Exception exception) {
            LOG.warn(
                    "阿里云 SMS 状态查询异常，投递状态保持未知 | providerType={} errorType={}",
                    TYPE,
                    exception.getClass().getSimpleName(),
                    exception);
            return new SmsProviderResult(
                    SmsDeliveryStatus.UNKNOWN,
                    requestId,
                    bizId,
                    exception.getClass().getSimpleName());
        }
    }

    /** 按部署凭据引用创建并缓存 SDK Client。 */
    private Client client(String credentialRef) {
        return clients.computeIfAbsent(credentialRef, ignored -> {
            AliyunSmsProperties.Credential credential = properties.getCredentials().get(credentialRef);
            if (credential == null) {
                throw new IllegalStateException("阿里云 SMS 凭据引用没有部署配置: " + credentialRef);
            }
            try {
                Config config = new Config()
                        .setAccessKeyId(required(credential.getAccessKeyId(), "AccessKey ID"))
                        .setAccessKeySecret(required(credential.getAccessKeySecret(), "AccessKey Secret"))
                        .setEndpoint(required(credential.getEndpoint(), "Endpoint"))
                        .setRegionId(required(credential.getRegionId(), "Region ID"));
                return new Client(config);
            } catch (Exception exception) {
                throw new NotificationSmsAliyunException("阿里云 SMS Client 创建失败", exception);
            }
        });
    }

    private String write(Map<String, String> parameters) {
        try {
            return objectMapper.writeValueAsString(parameters);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("阿里云 SMS 模板参数无法编码", exception);
        }
    }

    private static String required(String value, String name) {
        String checked = Objects.requireNonNull(value, name + "不能为空").strip();
        if (checked.isEmpty()) {
            throw new IllegalStateException(name + "不能为空");
        }
        return checked;
    }
}
