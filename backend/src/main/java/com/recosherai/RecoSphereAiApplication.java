package com.recosherai;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class RecoSphereAiApplication {

    public static void main(String[] args) {
        // The PostgreSQL JDBC driver forwards the JVM default timezone as the
        // connection "TimeZone" parameter. Some PostgreSQL builds reject legacy
        // zone aliases such as "Asia/Calcutta", so pin the application clock to
        // UTC instead of depending on the host machine's regional settings.
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(RecoSphereAiApplication.class, args);
    }
}
