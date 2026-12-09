package scene.support;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.support.WithSecurityContextFactory;
import org.springframework.transaction.support.TransactionTemplate;
import scene.common.security.TokenHolder;

class WithSceneUserFactory implements WithSecurityContextFactory<WithSceneUser> {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    @Override
    public SecurityContext createSecurityContext(WithSceneUser annotation) {
        TestUsers.TestLogin login = TestUsers.login(jdbc, tx, annotation.status());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new TokenHolder(login.userPublicId(), login.sessionPublicId()));
        return context;
    }
}
