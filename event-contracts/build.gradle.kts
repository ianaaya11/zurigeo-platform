// Versioned Kafka event contracts shared by every service (plain records, no framework deps),
// so a producer and its consumers cannot drift apart silently.
plugins { `java-library` }
