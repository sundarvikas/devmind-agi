package com.devmind.agi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;

@SpringBootApplication(
		scanBasePackages = {"com.devmind.agi", "com.devmindagi"},
		exclude = {DataSourceAutoConfiguration.class, HibernateJpaAutoConfiguration.class}
)
public class DevmindAgiApplication {

	public static void main(String[] args) {
		SpringApplication.run(DevmindAgiApplication.class, args);
	}

}
