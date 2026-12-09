package com.bookshop.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Enforces authenticated sessions and separates User-only inventory endpoints from Customer endpoints.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RoleAuthorizationFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String uri = request.getRequestURI();
        boolean isCatalogUserApi = uri.startsWith("/odata/v4/catalog/") || uri.equals("/odata/v4/catalog");
        boolean isCustomerApi = uri.startsWith("/odata/v4/customer/") || uri.equals("/odata/v4/customer");

        if (!isCatalogUserApi && !isCustomerApi) {
            filterChain.doFilter(request, response);
            return;
        }

        HttpSession session = request.getSession(false);
        String role = session != null ? (String) session.getAttribute(AuthController.SESSION_ROLE) : null;
        if (role == null) {
            writeODataError(response, HttpServletResponse.SC_UNAUTHORIZED, "Authentication required. Please sign in.");
            return;
        }

        if (isCatalogUserApi && !"USER".equals(role)) {
            writeODataError(response, HttpServletResponse.SC_FORBIDDEN, "User role is required to manage inventory.");
            return;
        }

        if (isCustomerApi && !"CUSTOMER".equals(role) && !"USER".equals(role)) {
            writeODataError(response, HttpServletResponse.SC_FORBIDDEN, "Access denied.");
            return;
        }

        filterChain.doFilter(request, response);
    }

    private static void writeODataError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(
            String.format("{\"error\":{\"code\":\"%d\",\"message\":\"%s\"}}", status, message.replace("\"", "'"))
        );
    }
}
