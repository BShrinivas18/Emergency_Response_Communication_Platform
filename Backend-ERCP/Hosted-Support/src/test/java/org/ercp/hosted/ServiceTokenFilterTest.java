package org.ercp.hosted;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class ServiceTokenFilterTest {
    private static final String TOKEN = "test-token-for-an-isolated-unit-test-only";

    @Test void requiresServiceAuthenticationForBusinessEndpoints() throws Exception {
        var filter = new ServiceTokenFilter(TOKEN, new HostedActivityWindow(Duration.ofMinutes(10)));
        for (String supplied : new String[] {"", "wrong", TOKEN}) {
            var request = new MockHttpServletRequest("POST", "/responders/assign-responder");
            request.addHeader(ServiceTokenFilter.HEADER, supplied);
            request.addHeader("X-ERCP-Actor", "forged-admin");
            var response = new MockHttpServletResponse();
            var reached = new AtomicBoolean();
            filter.doFilter(request, response, (req, res) -> reached.set(true));
            assertEquals(supplied.equals(TOKEN), reached.get());
            assertEquals(supplied.equals(TOKEN) ? 200 : 401, response.getStatus());
        }
    }

    @Test void onlyTheExactGetHealthPathIsPublic() throws Exception {
        var filter = new ServiceTokenFilter(TOKEN, new HostedActivityWindow(Duration.ofMinutes(10)));
        for (String path : new String[] {"/actuator/health", "/actuator/health/extra", "/actuator/env"}) {
            var request = new MockHttpServletRequest("GET", path);
            var response = new MockHttpServletResponse();
            var reached = new AtomicBoolean();
            filter.doFilter(request, response, (req, res) -> reached.set(true));
            assertEquals(path.equals("/actuator/health"), reached.get());
        }
        var post = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("POST", "/actuator/health"), post,
                (req, res) -> fail("POST must be protected"));
        assertEquals(401, post.getStatus());
    }

    @Test void rejectsMissingOrWeakServiceSecrets() {
        assertThrows(IllegalArgumentException.class,
                () -> new ServiceTokenFilter("short", new HostedActivityWindow(Duration.ofMinutes(10))));
    }

    @Test void onlyAuthenticatedInteractiveTrafficRestartsTheRetryWindow() throws Exception {
        var clock = new AtomicLong();
        var activity = new HostedActivityWindow(Duration.ofMinutes(10), clock::get);
        var filter = new ServiceTokenFilter(TOKEN, activity);
        clock.set(Duration.ofMinutes(11).toNanos());
        assertFalse(activity.active());
        for (String path : new String[] {"/actuator/health", "/responders/dispatch/1"}) {
            var request = new MockHttpServletRequest("GET", path);
            request.addHeader(ServiceTokenFilter.HEADER, TOKEN);
            filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {});
            assertFalse(activity.active(), "Health probes and background calls must not extend activity");
        }
        var request = new MockHttpServletRequest("GET", "/responders/1/offers");
        request.addHeader(ServiceTokenFilter.INTERACTIVE_HEADER, "true");
        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> fail("Missing service token"));
        assertFalse(activity.active());
        request.addHeader(ServiceTokenFilter.HEADER, TOKEN);
        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {});
        assertTrue(activity.active());
        clock.addAndGet(Duration.ofMinutes(10).toNanos());
        assertFalse(activity.active());
    }

    @Test void peersCannotForwardInteractiveMarkersButGatewayCan() {
        for (boolean gateway : new boolean[] {false, true}) {
            var request = new feign.RequestTemplate();
            request.header(ServiceTokenFilter.HEADER, "untrusted");
            request.header(ServiceTokenFilter.INTERACTIVE_HEADER, "true");
            new HostedConfiguration().serviceAuthentication(TOKEN, gateway).apply(request);
            assertEquals(java.util.List.of(TOKEN), java.util.List.copyOf(request.headers().get(ServiceTokenFilter.HEADER)));
            assertEquals(gateway, request.headers().containsKey(ServiceTokenFilter.INTERACTIVE_HEADER));
        }
    }
}
