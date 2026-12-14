package org.example.controller;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.security.MessageDigest;
import static java.nio.charset.StandardCharsets.UTF_8;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class InventoryGuard extends OncePerRequestFilter {
    @Value("${wms.advice.token:}") String token;
    @Value("${wms.proposal.key:}") String key;

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        if ((!token.isBlank() || !key.isBlank()) && req.getServletPath().startsWith("/api/wms/")
            && (token.isBlank() || !MessageDigest.isEqual(("Bearer "+token).getBytes(UTF_8),
               String.valueOf(req.getHeader("Authorization")).getBytes(UTF_8)))) {
            res.sendError(403);
            return;
        }
        chain.doFilter(req,res);
    }
}
