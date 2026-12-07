package com.zurigeo.notification.channel;

import com.zurigeo.notification.routing.Notification;

/** A delivery mechanism (log, webhook, later email/SMS). Throwing signals a retryable failure. */
public interface NotificationChannel {

    String name();

    void send(Notification n);
}
