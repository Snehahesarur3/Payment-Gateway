package com.example.paymentgateway.merchant;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Authenticates merchant API calls (/v1/**) with the X-Api-Key header.
 * The authenticated merchant is put on the request as the "merchant" attribute.
 * Phase 2: replace with Spring Security + hashed keys (store only a hash of the key, like passwords).
 */
@Component
public class ApiKeyAuthFilter extends OncePerRequestFilter {

    public static final String MERCHANT_ATTRIBUTE = "merchant";

    private final MerchantRepository merchantRepository;

    public ApiKeyAuthFilter(MerchantRepository merchantRepository) {
        this.merchantRepository = merchantRepository;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/v1/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String apiKey = request.getHeader("X-Api-Key");
        Merchant merchant = apiKey == null ? null : merchantRepository.findByApiKey(apiKey).orElse(null);

        if (merchant == null) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.getWriter().write("""
                    {"status":401,"title":"Unauthorized","detail":"Missing or invalid X-Api-Key header"}""");
            return;
        }

        request.setAttribute(MERCHANT_ATTRIBUTE, merchant);
        chain.doFilter(request, response);
    }
}
