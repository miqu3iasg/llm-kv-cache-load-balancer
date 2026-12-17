package io.github.miqu3iasg.llm_kv_cache_load_balancer;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class LlmKvCacheLoadBalancerApplicationTests {

	@Test
	void contextLoads() {
	}

}
