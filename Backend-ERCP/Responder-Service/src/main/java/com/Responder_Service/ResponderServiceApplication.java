package com.Responder_Service;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;

@org.springframework.scheduling.annotation.EnableScheduling
@org.springframework.data.jpa.repository.config.EnableJpaRepositories(basePackageClasses = com.Responder_Service.Repository.ResponderRepository.class)
@SpringBootApplication
@EnableDiscoveryClient
@EnableFeignClients
public class ResponderServiceApplication {

	public static void main(String[] args) {
		SpringApplication.run(ResponderServiceApplication.class, args);
	}

}
