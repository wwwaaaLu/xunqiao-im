package com.shanyangcode.userservice.loadbalancer;

import com.shanyangcode.common.constant.CommonConstant;
import jakarta.annotation.Resource;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class NettyServiceLocator {


    @Resource
    private DiscoveryClient discoveryClient;


    public String getServiceInstance(String userId){
        List<ServiceInstance> instances = discoveryClient.getInstances(CommonConstant.DISCOVERY_CLIENT_NAME);
        if (instances.isEmpty()) {
            return null;
        }
        ServiceInstance instance = new UrlHashLoadBalancer().select(instances, userId);

        // The discovery port is HTTP (Feign); WebSocket listens on a separate port.
        String advertisedPort = instance.getMetadata().get("websocket-port");
        if (advertisedPort == null || advertisedPort.isBlank()) {
            throw new IllegalStateException("RealTimeService must advertise websocket-port metadata");
        }
        int port;
        try {
            port = Integer.parseInt(advertisedPort);
        } catch (NumberFormatException e) {
            throw new IllegalStateException("Invalid advertised WebSocket port", e);
        }
        if (port < 1 || port > 65535) {
            throw new IllegalStateException("Invalid advertised WebSocket port");
        }
        return instance.getHost() + ":" + port + CommonConstant.NETTY_SERVICE_URI;
    }
}
