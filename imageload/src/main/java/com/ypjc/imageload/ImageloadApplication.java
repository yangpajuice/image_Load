package com.ypjc.imageload;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class ImageloadApplication {

	public static void main(String[] args) {
		SpringApplication.run(ImageloadApplication.class, args);
	}

}
