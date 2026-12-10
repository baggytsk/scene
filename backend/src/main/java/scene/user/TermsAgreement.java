package scene.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** 약관 동의 한 건. 덧붙이기만 한다 */
@Entity
@Table(name = "terms_agreements")
public class TermsAgreement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 30)
    private Terms type;

    @Column(nullable = false, updatable = false, length = 20)
    private String version;

    @Column(nullable = false, updatable = false)
    private Instant agreedAt;

    protected TermsAgreement() {
    }

    /** 지금 버전에 동의 */
    public TermsAgreement(long userId, Terms terms, Instant agreedAt) {
        this.userId = userId;
        this.type = terms;
        this.version = terms.version();
        this.agreedAt = agreedAt;
    }

    public Terms getType() {
        return type;
    }

    public String getVersion() {
        return version;
    }
}
