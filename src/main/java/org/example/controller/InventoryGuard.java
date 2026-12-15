package org.example.controller;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.security.MessageDigest;
import static java.nio.charset.StandardCharsets.UTF_8;
import org.example.service.AccessService;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class InventoryGuard extends OncePerRequestFilter {
    private final String token;
    private final AccessService access;
    private final org.example.service.AccountService accounts;
    public InventoryGuard(org.example.service.AccountService accounts, AccessService access, @Value("${wms.advice.token:}") String token) {
        this.access = access;
        this.accounts = accounts;
        this.token = token;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String path = req.getServletPath();
        if (path.startsWith("/api/system/")) {
            res.setHeader("Cache-Control","no-store");
            try { chain.doFilter(req,res); }
            finally { AccessService.clear(); }
            return;
        }
        if (!path.startsWith("/api/wms/")) {
            chain.doFilter(req,res);
            return;
        }
        if (token.isBlank() || !MessageDigest.isEqual(("Bearer "+token).getBytes(UTF_8),
               String.valueOf(req.getHeader("Authorization")).getBytes(UTF_8))) {
            res.sendError(403);
            return;
        }
        try {
            String session=req.getHeader("X-Wms-Session");
            var p = session!=null ? accounts.resolve(session) : access.enter(req.getHeader("X-Wms-Tenant"), req.getHeader("X-Wms-Warehouse"),
                                 req.getHeader("X-Wms-User"), req.getHeader("X-Wms-Role"));
            if (!path.equals("/api/wms/advice/access/self")) p.require("inventory:read");
            chain.doFilter(req,res);
        } catch (ResponseStatusException denied) {
            res.sendError(denied.getStatusCode().value());
        } finally {
            AccessService.clear();
        }
    }
}
