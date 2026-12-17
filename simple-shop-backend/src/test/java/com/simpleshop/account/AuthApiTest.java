package com.simpleshop.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.web.servlet.MvcResult;

import com.simpleshop.account.entity.BuyerAccount;
import com.simpleshop.common.auth.AuthRole;
import com.simpleshop.common.auth.PasswordHasher;
import com.simpleshop.common.time.DatabaseTimeProvider;
import com.simpleshop.testing.ApiTestBase;

class AuthApiTest extends ApiTestBase {

    private static final String BUYER_PASSWORD = "Buyer@1234";
    private static final String NEW_PASSWORD = "NewPass@1234";
    /** application-test.yml 里固定的验证码；正常环境走随机 6 位并打印到后端终端。 */
    private static final String PHONE_CODE = "246810";

    @Autowired
    private PlatformTransactionManager transactions;

    @Test
    @DisplayName("买家可以注册、登录、退出")
    void buyerCanRegisterLoginAndLogout() throws Exception {
        String username = unique("buyer-");
        assertApiCode(registerBuyer(username, BUYER_PASSWORD, uniqueBuyerPhone()), 0);

        String token = loginBuyer(username, BUYER_PASSWORD);
        assertThat(token).isNotBlank();
        assertThat(sessions.validate(token, AuthRole.BUYER)).isPresent();

        MvcResult logout = mockMvc.perform(delete("/api/buyer/auth/session")
                        .header("Authorization", bearer(token)))
                .andReturn();
        assertApiCode(logout, 0);
        assertThat(sessions.validate(token, AuthRole.BUYER)).isEmpty();
    }

    @Test
    @DisplayName("买家注册校验用户名、密码、电话，用户名与手机号都唯一")
    void buyerRegistrationValidatesFields() throws Exception {
        assertApiFieldError(registerBuyer(unique("buyer-"), "short", uniqueBuyerPhone()), "password");
        assertApiCode(registerBuyer(unique("buyer-"), BUYER_PASSWORD, "12345"), 10007);
        assertApiFieldError(registerBuyer("", BUYER_PASSWORD, uniqueBuyerPhone()), "username");

        String username = unique("buyer-");
        String phone = uniqueBuyerPhone();
        assertApiCode(registerBuyer(username, BUYER_PASSWORD, phone), 0);
        assertApiCode(registerBuyer(username, BUYER_PASSWORD, uniqueBuyerPhone()), 10005);
        // 同一手机号不能再注册另一个用户名；带短横的写法规范化后同样算重复。
        assertApiCode(registerBuyer(unique("buyer-"), BUYER_PASSWORD, phone), 10011);
        String dashed = phone.substring(0, 3) + "-" + phone.substring(3, 7) + "-" + phone.substring(7);
        assertApiCode(registerBuyer(unique("buyer-"), BUYER_PASSWORD, dashed), 10011);

        assertApiCode(registerBuyer(unique("buyer-"), BUYER_PASSWORD, uniqueBuyerPhone()), 0);
    }

    @Test
    @DisplayName("买家密码错误返回统一登录失败")
    void buyerLoginRejectsWrongPassword() throws Exception {
        String username = unique("buyer-");
        registerBuyer(username, BUYER_PASSWORD, uniqueBuyerPhone());

        MvcResult result = mockMvc.perform(post("/api/buyer/auth/session")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", username, "password", "Wrong@1234"))))
                .andReturn();

        assertApiCode(result, 10001);
    }

    @Test
    @DisplayName("手机验证码登录：未注册自动建号，验证码一次性使用，同号复用账号")
    void phoneCodeLoginCreatesAccount() throws Exception {
        String phone = uniqueBuyerPhone();
        JsonNode sent = sendPhoneCode(phone, "LOGIN");
        String code = PHONE_CODE;
        assertThat(sent.path("expire_at").asText()).isNotBlank();
        assertThat(sent.path("resend_after").asInt()).isEqualTo(60);
        assertThat(sent.has("dev_code")).isFalse();

        assertApiCode(phoneLogin(phone, wrongCode(code)), 10012);
        MvcResult login = phoneLogin(phone, code);
        assertApiCode(login, 0);
        JsonNode first = dataOf(login);
        assertThat(first.path("new_account").asBoolean()).isTrue();
        String token = first.path("token").asText();
        assertThat(token).isNotBlank();
        assertThat(sessions.validate(token, AuthRole.BUYER)).isPresent();

        BuyerAccount account = buyerAccounts.findByPhone(phone).orElseThrow();
        assertThat(account.getUsername()).isEqualTo(phone);
        // 隐式建号使用随机初始密码，不再是全站统一的临时口令。
        assertThat(PasswordHasher.matches("12345678", account.getPassword())).isFalse();
        assertThat(PasswordHasher.matches(phone, account.getPassword())).isFalse();

        // 验证码只能消费一次。
        assertApiCode(phoneLogin(phone, code), 10012);
        // 已消费后可立即重发；已有手机号再次登录不再建号。
        sendPhoneCode(phone, "LOGIN");
        String secondCode = PHONE_CODE;
        MvcResult second = phoneLogin(phone, secondCode);
        assertApiCode(second, 0);
        assertThat(dataOf(second).path("new_account").asBoolean()).isFalse();
        assertThat(buyerAccounts.findByPhone(phone)).isPresent();
        assertApiCode(registerBuyer(unique("buyer-"), BUYER_PASSWORD, phone), 10011);
    }

    @Test
    @DisplayName("手机号带短横仍归同一账号，验证码登录复用该账号")
    void phoneCodeLoginNormalizesPhone() throws Exception {
        String phone = uniqueBuyerPhone();
        String username = unique("buyer-");
        registerBuyer(username, BUYER_PASSWORD, phone);
        String dashed = phone.substring(0, 3) + "-" + phone.substring(3, 7) + "-"
                + phone.substring(7);

        sendPhoneCode(dashed, "LOGIN");
        MvcResult login = phoneLogin(phone, PHONE_CODE);
        assertApiCode(login, 0);
        assertThat(dataOf(login).path("new_account").asBoolean()).isFalse();
        String token = dataOf(login).path("token").asText();
        assertThat(buyerAccounts.findByPhone(phone).orElseThrow().getUsername()).isEqualTo(username);
        assertThat(sessions.validate(token, AuthRole.BUYER)).isPresent();
    }

    @Test
    @DisplayName("手机验证码重置密码：验证码登录自动建号的用户可设置密码并登录")
    void resetsPasswordByPhoneCode() throws Exception {
        String phone = uniqueBuyerPhone();
        sendPhoneCode(phone, "LOGIN");
        String token = dataOf(phoneLogin(phone, PHONE_CODE)).path("token").asText();
        assertThat(buyerAccounts.findByPhone(phone)).isPresent();

        // 用途隔离：LOGIN 码不能用于重置密码。
        sendPhoneCode(phone, "LOGIN");
        MvcResult wrongPurpose = resetPassword(phone, PHONE_CODE, NEW_PASSWORD);
        assertApiCode(wrongPurpose, 10012);

        sendPhoneCode(phone, "RESET_PASSWORD");
        String resetCode = PHONE_CODE;
        MvcResult reset = resetPassword(phone, resetCode, NEW_PASSWORD);
        assertApiCode(reset, 0);
        runAfterCommit();
        assertThat(sessions.validate(token, AuthRole.BUYER)).isEmpty();

        assertApiCode(loginBuyerResult(phone, "12345678"), 10001);
        assertThat(loginBuyer(phone, NEW_PASSWORD)).isNotBlank();
        // 重置密码的验证码也不能复用。
        assertApiCode(resetPassword(phone, resetCode, "Another@1234"), 10012);
        assertThat(buyerAccounts.findByPhone(phone)).isPresent();
    }

    @Test
    @DisplayName("买家校验原密码改密：成功后全部买家会话失效，旧口令不能再登录")
    void buyerChangesPassword() throws Exception {
        String username = unique("buyer-");
        String phone = uniqueBuyerPhone();
        registerBuyer(username, BUYER_PASSWORD, phone);
        String first = loginBuyer(username, BUYER_PASSWORD);
        String second = loginBuyer(username, BUYER_PASSWORD);

        MvcResult changed = buyerChangePassword(first, BUYER_PASSWORD, NEW_PASSWORD);
        assertApiCode(changed, 0);
        runAfterCommit();

        assertThat(sessions.validate(first, AuthRole.BUYER)).isEmpty();
        assertThat(sessions.validate(second, AuthRole.BUYER)).isEmpty();
        assertApiCode(loginBuyerResult(username, BUYER_PASSWORD), 10001);
        String relogin = loginBuyer(username, NEW_PASSWORD);
        assertThat(relogin).isNotBlank();

        MvcResult wrongOld = buyerChangePassword(relogin, "WrongOld@1234", "Another@1234");
        assertApiCode(wrongOld, 10003);
        MvcResult shortNew = buyerChangePassword(relogin, NEW_PASSWORD, "short");
        assertApiFieldError(shortNew, "new_password");
        MvcResult anonymous = mockMvc.perform(put("/api/buyer/auth/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "old_password", NEW_PASSWORD, "new_password", "Another@1234"))))
                .andReturn();
        assertApiStatusAndCode(anonymous, 401, 10002);
    }

    @Test
    @DisplayName("验证码重发受间隔限制，连续输错达上限后作废，过期验证码不可用")
    void phoneCodeGuards() throws Exception {
        String phone = uniqueBuyerPhone();
        MvcResult badPurpose = sendPhoneCodeResult(phone, "NOT_A_PURPOSE");
        assertApiCode(badPurpose, 10014);
        assertApiCode(sendPhoneCodeResult("12345", "LOGIN"), 10007);

        sendPhoneCode(phone, "LOGIN");
        assertApiCode(sendPhoneCodeResult(phone, "LOGIN"), 10013);
        // 不同用途的重发间隔互不影响。
        assertApiCode(sendPhoneCodeResult(phone, "RESET_PASSWORD"), 0);

        String exhaustedPhone = uniqueBuyerPhone();
        sendPhoneCode(exhaustedPhone, "LOGIN");
        String exhaustedCode = PHONE_CODE;
        for (int attempt = 0; attempt < 5; attempt++) {
            assertApiCode(phoneLogin(exhaustedPhone, wrongCode(exhaustedCode)), 10012);
        }
        assertApiCode(phoneLogin(exhaustedPhone, exhaustedCode), 10012);
        assertThat(buyerAccounts.existsByPhone(exhaustedPhone)).isFalse();
        // 作废后可重新发送新验证码。
        assertApiCode(sendPhoneCodeResult(exhaustedPhone, "LOGIN"), 0);

        String expiredPhone = uniqueBuyerPhone();
        sendPhoneCode(expiredPhone, "LOGIN");
        String expiredCode = PHONE_CODE;
        TransactionTemplate newTransaction = new TransactionTemplate(transactions);
        newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        newTransaction.executeWithoutResult(status -> jdbcTemplate.update("""
                update simpleshop_phone_verification_code
                   set expires_at = ?
                 where phone = ? and purpose = 'LOGIN' and consumed_at is null
                """, DatabaseTimeProvider.utcNow().minusSeconds(1), expiredPhone));
        assertApiCode(phoneLogin(expiredPhone, expiredCode), 10012);
        assertThat(buyerAccounts.existsByPhone(expiredPhone)).isFalse();
    }

    @Test
    @DisplayName("买家令牌不能访问卖家接口")
    void buyerTokenCannotCallSellerApi() throws Exception {
        String username = unique("buyer-");
        registerBuyer(username, BUYER_PASSWORD, uniqueBuyerPhone());
        String token = loginBuyer(username, BUYER_PASSWORD);

        MvcResult result = changePassword(token, "Abcd@1234", "NewPass@1234");

        assertApiStatusAndCode(result, 401, 10002);
    }

    @Test
    @DisplayName("卖家可以登录、改密，旧令牌立即失效且旧口令不可再登录")
    void sellerChangesPassword() throws Exception {
        String token = loginSeller("Abcd@1234");

        MvcResult changed = changePassword(token, "Abcd@1234", "NewPass@1234");
        assertApiCode(changed, 0);
        runAfterCommit();

        MvcResult oldToken = changePassword(token, "NewPass@1234", "Another@1234");
        assertApiStatusAndCode(oldToken, 401, 10002);

        MvcResult oldLogin = mockMvc.perform(post("/api/seller/auth/session")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("account", "seller", "password", "Abcd@1234"))))
                .andReturn();
        assertApiCode(oldLogin, 10001);

        MvcResult newLogin = mockMvc.perform(post("/api/seller/auth/session")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("account", "seller", "password", "NewPass@1234"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        assertThat(tokenOf(newLogin)).isNotBlank();
    }

    @Test
    @DisplayName("卖家改密时原密码错误返回 10003")
    void sellerWrongOldPassword() throws Exception {
        String token = loginSeller("Abcd@1234");

        MvcResult result = changePassword(token, "WrongOld@1234", "NewPass@1234");

        assertApiCode(result, 10003);
    }

    @Test
    @DisplayName("卖家改密时新密码过短返回字段级参数错误")
    void sellerShortNewPassword() throws Exception {
        String token = loginSeller("Abcd@1234");

        MvcResult result = changePassword(token, "Abcd@1234", "short");

        assertApiFieldError(result, "new_password");
    }

    @Test
    @DisplayName("卖家退出后令牌失效，重复退出仍成功")
    void sellerLogoutRevokesToken() throws Exception {
        String token = loginSeller("Abcd@1234");

        MvcResult logout = mockMvc.perform(delete("/api/seller/auth/session")
                        .header("Authorization", bearer(token)))
                .andReturn();
        assertApiCode(logout, 0);

        assertApiStatusAndCode(changePassword(token, "Abcd@1234", "NewPass@1234"), 401, 10002);

        MvcResult again = mockMvc.perform(delete("/api/seller/auth/session")
                        .header("Authorization", bearer(token)))
                .andReturn();
        assertApiCode(again, 0);
    }

    @Test
    @DisplayName("卖家密码错误返回统一登录失败")
    void sellerLoginRejectsWrongPassword() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/seller/auth/session")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("account", "seller", "password", "Wrong@1234"))))
                .andReturn();

        assertApiCode(result, 10001);
    }

    private MvcResult changePassword(String token, String oldPassword, String newPassword)
            throws Exception {
        return mockMvc.perform(put("/api/seller/auth/password")
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "old_password", oldPassword,
                                "new_password", newPassword))))
                .andReturn();
    }

    private MvcResult sendPhoneCodeResult(String phone, String purpose) throws Exception {
        return mockMvc.perform(post("/api/buyer/auth/phone-code")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("phone", phone, "purpose", purpose))))
                .andReturn();
    }

    private JsonNode sendPhoneCode(String phone, String purpose) throws Exception {
        MvcResult result = sendPhoneCodeResult(phone, purpose);
        assertApiCode(result, 0);
        return dataOf(result);
    }

    private MvcResult phoneLogin(String phone, String code) throws Exception {
        return mockMvc.perform(post("/api/buyer/auth/session/phone-code")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("phone", phone, "code", code))))
                .andReturn();
    }

    private MvcResult resetPassword(String phone, String code, String newPassword)
            throws Exception {
        return mockMvc.perform(post("/api/buyer/auth/password/reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "phone", phone, "code", code, "new_password", newPassword))))
                .andReturn();
    }

    private MvcResult buyerChangePassword(String token, String oldPassword, String newPassword)
            throws Exception {
        return mockMvc.perform(put("/api/buyer/auth/password")
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "old_password", oldPassword, "new_password", newPassword))))
                .andReturn();
    }

    private MvcResult loginBuyerResult(String username, String password) throws Exception {
        return mockMvc.perform(post("/api/buyer/auth/session")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", username, "password", password))))
                .andReturn();
    }

    private static String wrongCode(String code) {
        return code.equals("000000") ? "111111" : "000000";
    }
}
