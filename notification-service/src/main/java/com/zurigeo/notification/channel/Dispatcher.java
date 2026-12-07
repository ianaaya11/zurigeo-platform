package com.zurigeo.notification.channel;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.zurigeo.notification.routing.Notification;
import com.zurigeo.notification.routing.NotificationProperties;

/**
 * Sends a notification through every channel, at most once per dedupe key. A key is remembered
 * only after all channels succeed, so a failed send is retried rather than silently dropped.
 *
 * <p>Memory is bounded and per-instance: it stops duplicates from Kafka redelivery within a run,
 * not across restarts. A shared store (Redis / a table) is the upgrade if exactly-once matters.
 */
@Component
public class Dispatcher {

    private final List<NotificationChannel> channels;
    private final Set<String> sent;

    public Dispatcher(List<NotificationChannel> channels, NotificationProperties props) {
        this.channels = channels;
        int capacity = props.dedupeCapacity();
        this.sent = Collections.synchronizedSet(Collections.newSetFromMap(new LinkedHashMap<String, Boolean>(16, 0.75f, false) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                return size() > capacity;
            }
        }));
    }

    /** Returns true if sent, false if it was a duplicate. */
    public boolean dispatch(Notification n) {
        if (sent.contains(n.dedupeKey())) {
            return false;
        }
        for (NotificationChannel c : channels) {
            c.send(n);
        }
        sent.add(n.dedupeKey());
        return true;
    }

    public List<String> channelNames() {
        return channels.stream().map(NotificationChannel::name).toList();
    }
}
