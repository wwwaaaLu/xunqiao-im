package com.shanyangcode.userservice.loadbalancer;

import com.shanyangcode.common.constant.CommonConstant;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NettyServiceLocatorUnitTest {
    private NettyServiceLocator locator(String websocketPort) {
        DefaultServiceInstance instance = new DefaultServiceInstance("node-a", "RealTimeService",
                "127.0.0.1", 8102, false);
        if (websocketPort != null) instance.getMetadata().put("websocket-port", websocketPort);
        DiscoveryClient discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances(CommonConstant.DISCOVERY_CLIENT_NAME)).thenReturn(List.of(instance));
        NettyServiceLocator locator = new NettyServiceLocator();
        ReflectionTestUtils.setField(locator, "discoveryClient", discovery);
        return locator;
    }

    @Test
    void returnsWebSocketPortInsteadOfHttpRegistrationPort() {
        assertEquals("127.0.0.1:9101/ws/netty", locator("9101").getServiceInstance("1001"));
    }

    @Test
    void respectsDifferentNodeAdvertisedPort() {
        assertEquals("127.0.0.1:19201/ws/netty", locator("19201").getServiceInstance("1001"));
    }

    @Test
    void missingMetadataIsRejectedInsteadOfReturningWrongHttpPort() {
        assertThrows(IllegalStateException.class, () -> locator(null).getServiceInstance("1001"));
    }

    @Test
    void noRegisteredInstanceReturnsNoEndpoint() {
        DiscoveryClient discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances(CommonConstant.DISCOVERY_CLIENT_NAME)).thenReturn(List.of());
        NettyServiceLocator locator = new NettyServiceLocator();
        ReflectionTestUtils.setField(locator, "discoveryClient", discovery);
        assertNull(locator.getServiceInstance("1001"));
    }
}
