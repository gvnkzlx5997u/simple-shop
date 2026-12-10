package com.simpleshop.agent.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.simpleshop.common.config.AppProperties;

class PublicUrlBuilderTest {

    @Test
    @DisplayName("配置前缀后：相对路径变绝对地址，重复斜杠被吃掉")
    void absolutizesRelativePath() {
        AppProperties properties = new AppProperties();
        properties.setPublicBaseUrl("http://1.2.3.4/");
        PublicUrlBuilder builder = new PublicUrlBuilder(properties);

        assertThat(builder.absolute("/media/goods/a.jpg")).isEqualTo("http://1.2.3.4/media/goods/a.jpg");
        assertThat(builder.absolute("media/goods/a.jpg")).isEqualTo("http://1.2.3.4/media/goods/a.jpg");
    }

    @Test
    @DisplayName("已经是绝对地址：原样返回，不重复加前缀")
    void keepsAbsoluteUrlUntouched() {
        AppProperties properties = new AppProperties();
        properties.setPublicBaseUrl("http://1.2.3.4");
        PublicUrlBuilder builder = new PublicUrlBuilder(properties);

        assertThat(builder.absolute("https://cdn.example.com/a.jpg"))
                .isEqualTo("https://cdn.example.com/a.jpg");
    }

    @Test
    @DisplayName("未配置前缀：保持相对路径，且明确报告未配置")
    void fallsBackToRelativeWhenUnconfigured() {
        PublicUrlBuilder builder = new PublicUrlBuilder(new AppProperties());

        assertThat(builder.isConfigured()).isFalse();
        assertThat(builder.absolute("/media/a.jpg")).isEqualTo("/media/a.jpg");
    }
}
