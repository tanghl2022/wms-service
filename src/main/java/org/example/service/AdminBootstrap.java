package org.example.service;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** One-time provisioning in a new management tenant, only when explicitly requested. */
@Component
@ConditionalOnProperty(name="wms.bootstrap.enabled", havingValue="true")
public class AdminBootstrap implements ApplicationRunner {
    private final AdminService admin;
    public AdminBootstrap(AdminService admin) { this.admin=admin; }

    @Override public void run(ApplicationArguments args) {
        admin.provision(System.getenv("WMS_BOOTSTRAP_TENANT"), "平台管理",
            System.getenv("WMS_BOOTSTRAP_WAREHOUSE"), System.getenv("WMS_BOOTSTRAP_USER"),
            System.getenv("WMS_BOOTSTRAP_PASSWORD"), true);
    }
}
