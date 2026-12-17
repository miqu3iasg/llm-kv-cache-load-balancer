package io.github.miqu3iasg.llm_kv_cache_load_balancer;

import org.springframework.boot.SpringApplication;

public class TestLlmKvCacheLoadBalancerApplication {

	public static void main(String[] args) {
		SpringApplication.from(LlmKvCacheLoadBalancerApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
