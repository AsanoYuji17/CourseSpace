package cn.edu.course.identity;

import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class DeletedAccountSessions {
    private final SessionRegistry sessions;
    public DeletedAccountSessions(SessionRegistry sessions) { this.sessions = sessions; }

    @TransactionalEventListener
    public void afterDeletionCommitted(AccountDeletedEvent event) {
        for (Object principal : sessions.getAllPrincipals()) {
            if (principal instanceof UserDetails user && user.getUsername().equals(event.username())) {
                sessions.getAllSessions(principal, false).forEach(session -> session.expireNow());
            }
        }
    }
}
