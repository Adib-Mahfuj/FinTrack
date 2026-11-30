package com.adib.fintrack.security;

import com.adib.fintrack.util.JwtUtil;
import io.jsonwebtoken.ExpiredJwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
@RequiredArgsConstructor
public class JwtRequestFilter extends OncePerRequestFilter {

    private final UserDetailsService userDetailsService;
    private final JwtUtil jwtUtil;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        final String authorizationHeader = request.getHeader("Authorization");

        String username = null;
        String jwt = null;


        if (authorizationHeader != null && authorizationHeader.startsWith("Bearer ")) {
            jwt = authorizationHeader.substring(7);
            try {
                username = jwtUtil.extractUsername(jwt);
            } catch (ExpiredJwtException e) {
                // Routine: sessions expire. Debug level keeps bad tokens from flooding the log
                logger.debug("JWT Token expired");
            } catch (Exception e) {
                logger.debug("JWT Token rejected: " + e.getClass().getSimpleName());
            }
        }

        if (username != null && SecurityContextHolder.getContext().getAuthentication() == null) {

            UserDetails userDetails = loadUser(username);

            if (userDetails != null && isActive(userDetails) && jwtUtil.validateToken(jwt, userDetails)) {

                if (isIssuedBeforePasswordChange(jwt, userDetails)) {
                    // Not authenticated: the request ends in the normal 401 and the app sends the user to login
                    logger.debug("JWT rejected: issued before the last password change");
                } else {
                    UsernamePasswordAuthenticationToken authToken =
                            new UsernamePasswordAuthenticationToken(
                                    userDetails, null, userDetails.getAuthorities()
                            );

                    authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

                    SecurityContextHolder.getContext().setAuthentication(authToken);
                }
            }
        }

        filterChain.doFilter(request, response);
    }

    // A token of a deleted account must end in a normal 401, not a 500
    private UserDetails loadUser(String username) {
        try {
            return userDetailsService.loadUserByUsername(username);
        } catch (UsernameNotFoundException e) {
            logger.debug("JWT rejected: the account no longer exists");
            return null;
        }
    }

    private boolean isActive(UserDetails userDetails) {
        return !(userDetails instanceof AppUserDetails appUser) || appUser.isActive();
    }

    // Tokens issued before the password last changed must stop working
    private boolean isIssuedBeforePasswordChange(String jwt, UserDetails userDetails) {
        if (userDetails instanceof AppUserDetails appUser && appUser.getPasswordChangedAt() != null) {
            return jwtUtil.isIssuedBefore(jwt, appUser.getPasswordChangedAt());
        }
        return false;
    }
}