package cn.edu.course.identity;

import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class DatabaseUserDetailsService implements UserDetailsService {
    private final AccountMapper mapper;

    public DatabaseUserDetailsService(AccountMapper mapper) { this.mapper = mapper; }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        if (username == null || username.isBlank() || username.length() > 40) throw unavailable();
        AccountLoginRow account = mapper.findForLogin(username);
        // A teacher/student account without its profile cannot establish a usable identity.
        if (account == null || account.displayName() == null) throw unavailable();
        return new SignedInUser(account);
    }

    private UsernameNotFoundException unavailable() {
        return new UsernameNotFoundException("Account unavailable");
    }
}
