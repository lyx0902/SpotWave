package com.spotwave.common.util;

import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.context.ApplicationEvent;
import org.springframework.core.env.Environment;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Static Spring ApplicationContext accessor for SpotWave components.
 */
@Component("waveSpringUtil")
public class SpringUtil implements ApplicationContextAware {

    private static volatile ApplicationContext applicationContext;

    @Override
    public void setApplicationContext(@NonNull ApplicationContext context) throws BeansException {
        SpringUtil.applicationContext = context;
    }

    public static ApplicationContext getApplicationContext() {
        if (applicationContext == null) {
            throw new IllegalStateException("Spring ApplicationContext has not been initialized yet");
        }
        return applicationContext;
    }

    public static boolean isInitialized() {
        return applicationContext != null;
    }

    public static <T> T getBean(Class<T> beanClass) {
        return getApplicationContext().getBean(beanClass);
    }

    public static Object getBean(String beanName) {
        return getApplicationContext().getBean(beanName);
    }

    public static <T> T getBean(String beanName, Class<T> beanClass) {
        return getApplicationContext().getBean(beanName, beanClass);
    }

    public static <T> Map<String, T> getBeansOfType(Class<T> beanClass) {
        return getApplicationContext().getBeansOfType(beanClass);
    }

    public static String getProperty(String key) {
        Environment environment = getApplicationContext().getEnvironment();
        return environment.getProperty(key);
    }

    public static String getProperty(String key, String defaultValue) {
        Environment environment = getApplicationContext().getEnvironment();
        return environment.getProperty(key, defaultValue);
    }

    public static String getApplicationName() {
        return isInitialized() ? getProperty("spring.application.name", "spotwave") : "spotwave";
    }

    public static void publishEvent(ApplicationEvent event) {
        getApplicationContext().publishEvent(event);
    }
}
