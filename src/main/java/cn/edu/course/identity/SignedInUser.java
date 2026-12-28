package cn.edu.course.identity;

import java.util.List;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;

/** Spring's User erases the password after authentication; the session keeps only identity and authorities. */
public final class SignedInUser extends User {
    private static final long serialVersionUID = 1L;
    private final String displayName;
    private final AccountRole role;

    public SignedInUser(AccountLoginRow account) {
        super(account.username(), account.passwordHash(), account.enabled(), true, true, true,
                List.of(new SimpleGrantedAuthority("ROLE_" + account.role())));
        this.displayName = account.displayName();
        this.role = AccountRole.valueOf(account.role());
    }

    public String getDisplayName() { return displayName; }
    public AccountRole getRole() { return role; }
}
