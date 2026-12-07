package com.zurigeo.notification.channel;

import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.zurigeo.notification.routing.Notification;

/**
 * Posts {"text": ...} to a Slack/Teams-compatible incoming webhook. Only exists when
 * zurigeo.notify.webhook.url is set and non-blank (env ZURIGEO_NOTIFY_WEBHOOK_URL; docker compose
 * passes an empty string when unset). The URL is a secret.
 */
@Component
@ConditionalOnExpression("!'${zurigeo.notify.webhook.url:}'.isBlank()")
public class WebhookChannel implements NotificationChannel {

    private final RestClient http;

    public WebhookChannel(RestClient.Builder builder, @Value("${zurigeo.notify.webhook.url}") String url) {
        this.http = builder.baseUrl(url).build();
    }

    @Override
    public String name() {
        return "webhook";
    }

    @Override
    public void send(Notification n) {
        String mention = Notification.DUTY_TEAM.equals(n.audience()) ? "" : "@" + n.audience() + " ";
        http.post().contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("text", mention + "*" + n.title() + "*\n" + n.body()))
                .retrieve().toBodilessEntity();   // 4xx/5xx throw -> Kafka error handler retries
    }
}
