package io.github.ondrakodat.codevisualiser;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class CodeVisualiserApplication {

    public static void main(String[] args) {
        SpringApplication.run(CodeVisualiserApplication.class, args);
    }
}
