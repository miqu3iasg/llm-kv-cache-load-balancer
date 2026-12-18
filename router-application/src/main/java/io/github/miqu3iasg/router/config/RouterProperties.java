package io.github.miqu3iasg.router.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

import java.net.URI;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;

/**
 * Externalized configuration properties for the router.
 *
 * <p>This record binds configuration properties under the {@code router} prefix
 * and validates them through Jakarta Bean Validation. When registered with
 * Spring Boot, invalid configuration prevents the application from starting.
 *
 * <p><b>Invariants:</b>
 * <ul>
 *   <li>{@code policy}, {@code backends}, {@code timeouts} and {@code request}
 *       are required;</li>
 *   <li>{@code backends} must not be empty;</li>
 *   <li>backend identifiers must not be blank and must be unique;</li>
 *   <li>{@code backends} is stored as an immutable defensive copy;</li>
 *   <li>connection timeouts must be positive;</li>
 *   <li>the maximum request body size must be positive.</li>
 * </ul>
 *
 * <p><b>Thread-safety:</b> instances are safe for concurrent use because the
 * record components are immutable, and the backend list is defensively copied.
 *
 * <p><b>Configuration example:</b>
 * <pre>{@code
 * router.policy=ROUND_ROBING
 *
 * router.backends[0].id=backend-1
 * router.backends[0].url=http://localhost:8081
 *
 * router.backends[1].id=backend-2
 * router.backends[1].url=http://localhost:8082
 *
 * router.timeouts.connect=2s
 * router.request.max-body-size=10MB
 * }</pre>
 *
 * @author Miquéias Alves Medeiros
 * @version 1.0
 * @param policy   routing policy used to select a backend; required
 * @param backends available backends for request forwarding; required, non-empty,
 *                 with unique, non-blank identifiers
 * @param timeouts timeout settings applied to backend connections; required
 * @param request  request-related configuration; required
 * @see RoutingPolicyType
 * @see BackendProperties
 * @see Timeouts
 * @see Request
 * @see <a href="https://docs.spring.io/spring-boot/reference/features/external-config.html">
 *      Spring Boot - Externalized Configuration</a>
 * @since 1.0
 */
@Validated
@ConfigurationProperties(prefix = "router")
public record RouterProperties(
        @NotNull RoutingPolicyType policy,
        @NotEmpty List<@Valid BackendProperties> backends,
        @NotNull @Valid Timeouts timeouts,
        @NotNull @Valid Request request) {

    /**
     * Creates a router configuration after enforcing additional invariants.
     *
     * <p>Checks that all backend identifiers are unique and replaces the
     * provided backend list with an immutable defensive copy.
     *
     * @throws IllegalArgumentException if two or more backends share the same identifier
     */
    public RouterProperties {
        if (backends != null) {
            var seen = new HashSet<String>();

            for (var backend : backends) {
                if (!seen.add(backend.id())) {
                    throw new IllegalArgumentException("Duplicated backend id: " + backend.id());
                }
            }

            backends = List.copyOf(backends);
        }
    }

    /**
     * Represents a backend to which the router can forward requests.
     *
     * @param id  unique backend identifier; must not be null, empty or blank
     * @param url backend base URI; required
     */
    public record BackendProperties(@NotBlank String id, @NotNull URI url) {}

    /**
     * Defines timeout settings for communication with backends.
     *
     * <p>Connection timeouts must be strictly positive.
     *
     * @param connect maximum time allowed to establish a connection with a backend;
     *                must be positive
     * @throws IllegalArgumentException if the connection timeout is zero or negative
     */
    public record Timeouts(@NotNull Duration connect) {

        public Timeouts {
            if (connect != null && (connect.isNegative() || connect.isZero())) {
                throw new IllegalArgumentException("Connect timeout must be positive");
            }
        }
    }

    /**
     * Defines limits and constraints applied to incoming requests.
     *
     * <p>The maximum request body size must be strictly positive.
     *
     * @param maxBodySize maximum permitted request body size; must be positive
     * @throws IllegalArgumentException if the maximum body size is zero or negative
     */
    public record Request(@NotNull DataSize maxBodySize) {

        public Request {
            if (maxBodySize != null && maxBodySize.toBytes() <= 0) {
                throw new IllegalArgumentException("max-body-size must be positive");
            }
        }
    }
}
