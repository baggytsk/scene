package scene.share;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import scene.common.web.ShareProperties;

@Configuration(proxyBeanMethods = false)
class ShareConfig {

    /** 보안 필터보다 앞. 공유 호스트 설정이 없거나 나누지 않으면(local) 걸지 않는다 */
    @Bean
    FilterRegistrationBean<ShareHostFilter> shareHostFilter(ShareProperties share) {
        String host = share.separateHost() ? share.host() : null;
        FilterRegistrationBean<ShareHostFilter> bean = new FilterRegistrationBean<>(
                new ShareHostFilter(host == null ? "" : host));
        bean.setEnabled(host != null);
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return bean;
    }
}
