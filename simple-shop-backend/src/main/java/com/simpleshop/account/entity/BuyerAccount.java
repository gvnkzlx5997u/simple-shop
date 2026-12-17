package com.simpleshop.account.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.simpleshop.common.id.Ids;
import com.simpleshop.common.time.DatabaseTimeProvider;

/**
 * 买家账号。用户名与手机号都唯一；手机号是隐式注册与验证码登录的身份锚。
 *
 * <p>收货地址不在账号上：阶段四起地址由地址簿维护，账号只保留身份信息。
 */
@Entity
@Table(name = "simpleshop_buyer_account")
public class BuyerAccount {

    @Id
    @Column(length = 50)
    private String id;

    @Column(nullable = false, unique = true, length = 50)
    private String username;

    @Column(nullable = false, length = 100)
    private String password;

    @Column(nullable = false, length = 20)
    private String phone;

    @Column(name = "create_at", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime createAt;

    protected BuyerAccount() {
    }

    public static BuyerAccount register(String username, String passwordHash, String phone) {
        BuyerAccount value = new BuyerAccount();
        value.id = Ids.next("BA");
        value.username = username;
        value.password = passwordHash;
        value.phone = phone;
        return value;
    }

    @PrePersist
    void prePersist() {
        if (createAt == null) {
            createAt = DatabaseTimeProvider.utcNow();
        }
    }

    public String getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getPassword() {
        return password;
    }

    public String getPhone() {
        return phone;
    }

    public LocalDateTime getCreateAt() {
        return createAt;
    }

    public void changePassword(String passwordHash) {
        this.password = passwordHash;
    }
}
