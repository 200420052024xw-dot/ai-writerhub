
package com.writerhub.security;

import com.writerhub.entity.User;
import com.writerhub.entity.UserSession;
import com.writerhub.repository.UserRepository;
import com.writerhub.repository.UserSessionRepository;
import com.writerhub.util.SessionUtil;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Optional;

@Component
public class SessionAuthenticationFilter extends OncePerRequestFilter {

    private static final String SESSION_COOKIE_NAME = "writerhub_session";

    private final SessionUtil sessionUtil;
    private final UserSessionRepository userSessionRepository;
    private final UserRepository userRepository;

    public SessionAuthenticationFilter(SessionUtil sessionUtil,
                                       UserSessionRepository userSessionRepository,
                                       UserRepository userRepository) {
        this.sessionUtil = sessionUtil;
        this.userSessionRepository = userSessionRepository;
        this.userRepository = userRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        try {
            String token = getTokenFromCookie(request);

            if (token != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                String tokenHash = sessionUtil.hashToken(token);
                Optional<UserSession> sessionOpt = userSessionRepository.findById(tokenHash);

                if (sessionOpt.isPresent()) {
                    UserSession session = sessionOpt.get();
                    if (session.getExpiresAt().isAfter(LocalDateTime.now())) {
                        Optional<User> userOpt = userRepository.findById(session.getUserId());
                        if (userOpt.isPresent()) {
                            User user = userOpt.get();
                            UsernamePasswordAuthenticationToken authToken = new UsernamePasswordAuthenticationToken(
                                    user.getId(),
                                    null,
                                    Collections.singletonList(new SimpleGrantedAuthority("USER"))
                            );
                            authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                            SecurityContextHolder.getContext().setAuthentication(authToken);
                            UserContext.setUserId(user.getId());
                        }
                    } else {
                        userSessionRepository.delete(session);
                    }
                }
            }

            filterChain.doFilter(request, response);
        } finally {
            UserContext.clear();
        }
    }

    private String getTokenFromCookie(HttpServletRequest request) {
        if (request.getCookies() != null) {
            for (var cookie : request.getCookies()) {
                if (SESSION_COOKIE_NAME.equals(cookie.getName())) {
                    return cookie.getValue();
                }
            }
        }
        return null;
    }
}
