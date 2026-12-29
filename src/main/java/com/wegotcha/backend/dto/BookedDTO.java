package com.wegotcha.backend.dto;

import lombok.*;

/** Who and what a direct booking is for, so its card can show a face and a picture. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BookedDTO {
    /** The gigster's or the business's name. */
    private String name;
    private String avatarUrl;
    /** The first booked service that has a picture. */
    private String photo;
    /** Client only, and only while the accepted work is on. */
    private String phone;
}
