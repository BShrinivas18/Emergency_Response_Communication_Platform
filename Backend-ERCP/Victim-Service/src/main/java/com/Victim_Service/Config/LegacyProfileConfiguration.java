package com.Victim_Service.Config;

import com.User_Service.Controller.UserController;
import com.User_Service.Model.User;
import com.User_Service.Repository.UserRepository;
import com.User_Service.Service.UserService;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jpa.EntityManagerFactoryBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ercp.directory.enabled", havingValue = "true")
@EnableJpaRepositories(basePackageClasses = UserRepository.class,
        entityManagerFactoryRef = "directoryEmf", transactionManagerRef = "directoryTransactions")
@Import({UserController.class, UserService.class})
public class LegacyProfileConfiguration {
    @Bean(defaultCandidate = false)
    @ConfigurationProperties("ercp.directory.pool")
    HikariDataSource directoryPool() {
        var pool = new HikariDataSource();
        pool.setPoolName("directory");
        pool.setMaximumPoolSize(2);
        pool.setMinimumIdle(0);
        pool.setIdleTimeout(30000);
        return pool;
    }

    @Bean(defaultCandidate = false)
    LocalContainerEntityManagerFactoryBean directoryEmf(EntityManagerFactoryBuilder builder,
            @Qualifier("directoryPool") HikariDataSource pool) {
        return builder.dataSource(pool).packages(User.class).persistenceUnit("directory").build();
    }

    @Bean(defaultCandidate = false)
    JpaTransactionManager directoryTransactions(@Qualifier("directoryEmf") EntityManagerFactory factory) {
        return new JpaTransactionManager(factory);
    }
}
