package com.zurigeo.notification.channel;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.zurigeo.notification.routing.Notification;

/** Always on: the audit trail of what was sent, and the only channel needed for a local demo. */
@Component
public class LogChannel implements NotificationChannel {

    private static final Logger log = LoggerFactory.getLogger("notifications");

    @Override
    public String name() {
        return "log";
    }

    @Override
    public void send(Notification n) {
        log.info("to={} | {} | {}", n.audience(), n.title(), n.body().replace('\n', ' '));
    }
}
