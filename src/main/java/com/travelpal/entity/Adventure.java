package com.travelpal.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "adventures")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class Adventure {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "plan_id", nullable = false)
    private Plan plan;

    @Column(name = "started_at", nullable = false, updatable = false)
    private LocalDateTime startedAt = LocalDateTime.now();

    @Column(nullable = false, length = 15)
    @Enumerated(EnumType.STRING)
    private Status status = Status.ACTIVE;

    /** The plan day the user was on at dayStartedOn. The real current day adds one for every midnight since then. */
    @Column(name = "current_day", nullable = false)
    private Integer currentDay = 1;

    /** The user's own date (not the server's) when currentDay was last set. */
    @Column(name = "day_started_on", nullable = false)
    private LocalDate dayStartedOn = LocalDate.now();

    @OneToMany(mappedBy = "adventure", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Visit> visits = new ArrayList<>();

    public enum Status { ACTIVE, COMPLETED, ABANDONED }
}
