package com.akhil.skipq.repository;

import com.akhil.skipq.entity.ServiceCounter;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ServiceCounterRepository extends JpaRepository<ServiceCounter, Long> {
}
