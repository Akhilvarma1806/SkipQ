package com.akhil.skipq.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "service_counter")
@Getter
@Setter
@NoArgsConstructor
public class ServiceCounter {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 255)
    private String name;

    @Column(name = "avg_minutes", nullable = false)
    private Integer avgMinutes;

    @Column(name = "last_token_number", nullable = false)
    private Integer lastTokenNumber = 0;

    @Column(nullable = false)
    private boolean active = true;
}
