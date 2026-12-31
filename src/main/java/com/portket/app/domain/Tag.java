package com.portket.app.domain;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.List;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@SuperBuilder
@Entity
@Table(name = "tags",
        uniqueConstraints = @UniqueConstraint(columnNames = "name"))
public class Tag extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, length = 100)
    private String name;

    // 시각 메타. 모두 nullable.
    @Column(length = 32)
    private String color;

    @Column(length = 255)
    private String note;

    @OneToMany(mappedBy = "tag", cascade = CascadeType.ALL, orphanRemoval = true)
    List<InstrumentTag> instrumentTags;

    public void addInstrumentTags(List<InstrumentTag> instrumentTags) {
        this.instrumentTags = instrumentTags;
    }

    /**
     * 시각 메타 부분 갱신. null 인 인자는 기존 값 보존 (PATCH semantic).
     */
    public void updateVisualMeta(String color, String note) {
        if (color != null) this.color = color;
        if (note != null)  this.note = note;
    }
}
