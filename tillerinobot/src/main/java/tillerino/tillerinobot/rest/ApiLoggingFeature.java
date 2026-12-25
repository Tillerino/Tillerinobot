package tillerino.tillerinobot.rest;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import jakarta.annotation.Priority;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.container.PreMatching;
import javax.inject.Inject;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.tillerino.ppaddict.util.MdcUtils;
import org.tillerino.ppaddict.util.MdcUtils.MdcAttributes;
import tillerino.tillerinobot.RateLimiter;

/** General logging for API. Also sets/logs rate limiter options. */
@Slf4j
public class ApiLoggingFeature {
    @PreMatching
    @RequiredArgsConstructor(onConstructor = @__(@Inject))
    public static class SetPath implements ContainerRequestFilter {
        @Override
        public void filter(ContainerRequestContext requestContext) {
            MDC.clear();
            MDC.put(MdcUtils.MDC_API_PATH, requestContext.getUriInfo().getPath());
        }
    }

    @Priority(Priorities.USER)
    @RequiredArgsConstructor(onConstructor = @__(@Inject))
    public static class Before implements ContainerRequestFilter {
        private final RateLimiter rateLimiter;

        @Override
        public void filter(ContainerRequestContext requestContext) {
            rateLimiter.setThreadPriority(RateLimiter.REQUEST);
            // clear blocked time in case it wasn't cleared by the last thread
            rateLimiter.blockedTime();
        }
    }

    @Priority(Priorities.USER)
    @RequiredArgsConstructor(onConstructor = @__(@Inject))
    public static class After implements ContainerResponseFilter {
        private final RateLimiter rateLimiter;

        @Override
        @SuppressFBWarnings(
                value = "RCN_REDUNDANT_NULLCHECK_WOULD_HAVE_BEEN_A_NPE",
                justification = "For the try-with. Looks like this is a Java 13 bug in Spotbugs 3.1.11")
        public void filter(ContainerRequestContext requestContext, ContainerResponseContext responseContext) {
            rateLimiter.clearThreadPriority();
            try (MdcAttributes mdc = MdcUtils.with(MdcUtils.MCD_OSU_API_RATE_BLOCKED_TIME, rateLimiter.blockedTime())) {
                mdc.add(MdcUtils.MDC_API_STATUS, responseContext.getStatus());
                log.debug("API call finished");
            }
            MDC.clear();
        }
    }
}
