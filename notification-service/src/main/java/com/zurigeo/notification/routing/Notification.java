package com.zurigeo.notification.routing;

/**
 * Something worth telling a person.
 *
 * @param dedupeKey stable per source event, so a redelivered Kafka record is not sent twice
 * @param audience  who it is for: {@link #DUTY_TEAM} or an officer's username
 */
public record Notification(String dedupeKey, String audience, String severity, String title, String body) {

    public static final String DUTY_TEAM = "duty-team";
}
