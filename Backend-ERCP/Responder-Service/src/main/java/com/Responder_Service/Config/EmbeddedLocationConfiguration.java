package com.Responder_Service.Config;

import com.Location_Service.Controller.LocationController;
import com.Location_Service.Model.Location;
import com.Location_Service.Repository.LocationRepository;
import com.Location_Service.Service.LocationService;
import com.Location_Service.Controller.PlaceDirectoryController;
import com.Responder_Service.FeignClient.LocationServiceClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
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
@ConditionalOnProperty(name = "ercp.location.enabled", havingValue = "true")
@EnableJpaRepositories(basePackageClasses = LocationRepository.class,
        entityManagerFactoryRef = "locationEmf", transactionManagerRef = "locationTransactions")
@Import(LocationController.class)
public class EmbeddedLocationConfiguration {
    @Bean(defaultCandidate = false)
    @ConfigurationProperties("ercp.location.pool")
    HikariDataSource locationPool() {
        var pool = new HikariDataSource();
        pool.setPoolName("location");
        pool.setMaximumPoolSize(2);
        pool.setMinimumIdle(0);
        pool.setIdleTimeout(30000);
        return pool;
    }

    @Bean(defaultCandidate = false)
    LocalContainerEntityManagerFactoryBean locationEmf(EntityManagerFactoryBuilder builder,
            @Qualifier("locationPool") HikariDataSource pool) {
        return builder.dataSource(pool).packages(Location.class).persistenceUnit("location").build();
    }

    @Bean(defaultCandidate = false)
    JpaTransactionManager locationTransactions(@Qualifier("locationEmf") EntityManagerFactory factory) {
        return new JpaTransactionManager(factory);
    }

    @Bean
    LocationService locationService(LocationRepository locations, @Qualifier("locationPool") HikariDataSource pool,
                                    @Qualifier("locationTransactions") JpaTransactionManager transactions) {
        return new LocationService(locations, new JdbcTemplate(pool), transactions);
    }

    @Bean
    PlaceDirectoryController placeDirectory(@Qualifier("locationPool") HikariDataSource pool,
                                           @Value("${ercp.spatial.enabled:false}") boolean spatial) {
        return new PlaceDirectoryController(new NamedParameterJdbcTemplate(pool), spatial);
    }

    @Bean
    LocationServiceClient dispatchLocations(LocationService locations, PlaceDirectoryController directory) {
        return new DispatchLocations(locations, directory);
    }
}
