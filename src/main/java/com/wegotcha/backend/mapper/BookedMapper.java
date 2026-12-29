package com.wegotcha.backend.mapper;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.BookedDTO;
import com.wegotcha.backend.dto.JobPostDTO;
import com.wegotcha.backend.repository.GigsterServiceRepository;
import com.wegotcha.backend.repository.ServiceProviderRepository;
import com.wegotcha.backend.repository.UserRepository;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class BookedMapper {
    private BookedMapper() {}

    /** Adds the booked person and service picture to every direct booking in a list, with one lookup per kind. */
    public static void fill(List<JobPostDTO> jobs, boolean forClient, UserRepository users,
                            GigsterServiceRepository services, ServiceProviderRepository providers) {
        List<JobPostDTO> gigsterJobs = jobs.stream().filter(j -> j.getTargetGigsterId() != null).toList();
        if (!gigsterJobs.isEmpty()) {
            Map<Long, User> people = byId(users.findAllById(ids(gigsterJobs.stream().map(JobPostDTO::getTargetGigsterId))), User::getId);
            Map<Long, GigsterService> booked = byId(services.findAllById(ids(gigsterJobs.stream().flatMap(BookedMapper::itemIds))), GigsterService::getId);
            for (JobPostDTO j : gigsterJobs) {
                User u = people.get(j.getTargetGigsterId());
                if (u == null) continue;
                String photo = firstText(itemIds(j).map(booked::get).filter(Objects::nonNull).flatMap(BookedMapper::pictures));
                j.setBooked(new BookedDTO(UserMapper.toSummary(u).getFullName(), u.getProfileImage(), photo, phone(j, forClient, u)));
            }
        }
        List<JobPostDTO> providerJobs = jobs.stream()
            .filter(j -> j.getTargetGigsterId() == null && j.getTargetProviderId() != null).toList();
        if (!providerJobs.isEmpty()) {
            Map<Long, ServiceProvider> found = byId(providers.findAllById(ids(providerJobs.stream().map(JobPostDTO::getTargetProviderId))), ServiceProvider::getId);
            for (JobPostDTO j : providerJobs) {
                ServiceProvider p = found.get(j.getTargetProviderId());
                if (p == null) continue;
                Map<Long, ServicePackage> packages = byId(p.getPackages(), ServicePackage::getId);
                String photo = firstText(Stream.concat(
                    itemIds(j).map(packages::get).filter(Objects::nonNull).map(ServicePackage::getImage),
                    Stream.ofNullable(p.getThumbnailImage())));
                j.setBooked(new BookedDTO(p.getName(), p.getThumbnailImage(), photo, phone(j, forClient, p.getOwner())));
            }
        }
    }

    /** Same moment as the contact numbers in ApplicationMapper: both sides accepted. */
    private static String phone(JobPostDTO j, boolean forClient, User u) {
        return forClient && j.getStatus() == JobStatus.IN_PROGRESS ? u.getPhone() : null;
    }

    private static Stream<Long> itemIds(JobPostDTO j) {
        return j.getOrderItems() == null ? Stream.empty() : j.getOrderItems().stream().map(OrderItem::getProductId);
    }

    private static Stream<String> pictures(GigsterService s) {
        return Stream.concat(Stream.ofNullable(s.getImage()), s.getPhotos() == null ? Stream.empty() : s.getPhotos().stream());
    }

    private static String firstText(Stream<String> values) {
        return values.filter(v -> v != null && !v.isBlank()).findFirst().orElse(null);
    }

    private static Set<Long> ids(Stream<Long> ids) {
        return ids.filter(Objects::nonNull).collect(Collectors.toSet());
    }

    private static <T> Map<Long, T> byId(List<T> rows, Function<T, Long> id) {
        return rows.stream().collect(Collectors.toMap(id, Function.identity(), (a, b) -> a));
    }
}
