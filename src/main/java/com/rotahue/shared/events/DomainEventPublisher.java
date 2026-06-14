/*
 * RotaHue — domain-event publisher.
 *
 * A thin, typed seam over Spring's ApplicationEventPublisher (HLD §3.1.1, §3.3). Giving
 * modules one place to publish through keeps publishing uniform and provides a single
 * point to add cross-cutting logging or, later, Spring Modulith event externalisation.
 */
package com.rotahue.shared.events;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Publishes {@link DomainEvent}s to in-process listeners.
 */
@Component
public class DomainEventPublisher {

	private static final Logger log = LoggerFactory.getLogger(DomainEventPublisher.class);

	private final ApplicationEventPublisher publisher;

	public DomainEventPublisher(ApplicationEventPublisher publisher) {
		this.publisher = publisher;
	}

	/**
	 * Publishes a domain event. When called inside a transaction, after-commit listeners
	 * fire only once that transaction commits — so reactions never observe rolled-back state.
	 *
	 * @param event the event to dispatch
	 */
	public void publish(DomainEvent event) {
		log.debug("Publishing domain event: {}", event.getClass().getSimpleName());
		publisher.publishEvent(event);
	}
}
