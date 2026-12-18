package io.github.miqu3iasg.router.config;

/**
 * Defines the routing policies supported by the router.
 *
 * <p>Each policy is associated with a string identifier that can be used
 * to reference it in configuration files or other external interfaces.
 *
 * @author Miquéias Alves Medeiros
 * @version 1.0
 * @since 1.0
 */
public enum RoutingPolicyType {

    /** Selects a routing target at random. */
    RANDOM("random"),

    /** Distributes requests among routing targets in sequential order. */
    ROUND_ROBIN("round_robin"),

    /** Selects the routing target with the fewest in-flight requests. */
    LEAST_INFLIGHT("least_inflight");

    /** The string identifier associated with this routing policy. */
    private String type;

    /**
     * Creates a routing policy with the specified identifier.
     *
     * @param type the string identifier associated with the policy
     */
    private RoutingPolicyType(String type) {
        this.type = type;
    }

    /**
     * Returns the string identifier associated with this routing policy.
     *
     * @return the routing policy identifier
     */
    public String getType() {
        return this.type;
    }
}
