package com.project.template.user;

import static org.assertj.core.api.Assertions.assertThat;

import com.project.template.ApiIntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 같은 사용자를 두 트랜잭션이 고칠 때 서로의 변경을 덮어쓰지 않아야 한다.
 * 예: 본인 비밀번호 변경(bcrypt 로 수백 ms)이 진행되는 사이 관리자가 사용 중지·역할 변경을 커밋.
 */
class UserConcurrentUpdateIntegrationTest extends ApiIntegrationTestBase {

    @Autowired
    PlatformTransactionManager transactionManager;

    @Test
    void ownPasswordChangeDoesNotRevertConcurrentAdminDisableAndRoleChange() {
        User created = createUser(UserRole.USER);
        TransactionTemplate outer = new TransactionTemplate(transactionManager);
        TransactionTemplate admin = new TransactionTemplate(transactionManager);
        admin.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        outer.executeWithoutResult(status -> {
            User mine = userRepository.findById(created.getId()).orElseThrow();   // 사용 중 · USER 로 읽음

            admin.executeWithoutResult(s -> {
                User target = userRepository.findById(created.getId()).orElseThrow();
                target.disable();
                target.changeRole(UserRole.ADMIN);
            });

            mine.changeOwnPassword("{noop}changed");
        });

        User after = userRepository.findById(created.getId()).orElseThrow();
        assertThat(after.isEnabled()).isFalse();
        assertThat(after.getRole()).isEqualTo(UserRole.ADMIN);
        assertThat(after.getPassword()).isEqualTo("{noop}changed");
    }
}
