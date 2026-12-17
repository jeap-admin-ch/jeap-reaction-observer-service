package ch.admin.bit.jeap.reaction.observer.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
interface JpaActionRepository extends JpaRepository<ActionEntity, Long> {
}
