package com.wegotcha.backend.controller;

import com.wegotcha.backend.domain.PhotoUpload;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.service.CloudinaryService;
import com.wegotcha.backend.service.PhotoUploadService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/uploads")
@RequiredArgsConstructor
public class UploadController {
    private final CloudinaryService cloudinaryService;
    private final PhotoUploadService photoUploads;
    private final CurrentUser currentUser;

    @PostMapping("/profile")
    public java.util.Map<String,String> profile(@RequestParam("file") MultipartFile file) {
        return java.util.Map.of("url", photoUploads.upload(currentUser.get().getId(), PhotoUpload.Kind.PROFILE, file));
    }
    @PostMapping("/gig")
    public java.util.Map<String,String> gig(@RequestParam("file") MultipartFile file) {
        return java.util.Map.of("url", photoUploads.upload(currentUser.get().getId(), PhotoUpload.Kind.GIG, file));
    }
    @PostMapping("/merchant")
    public java.util.Map<String,String> merchant(@RequestParam("file") MultipartFile file) {
        var r = cloudinaryService.upload(file, "gig-marketplace/merchants");
        return java.util.Map.of("url", r.secureUrl());
    }
    @PostMapping("/merchant-product")
    public java.util.Map<String,String> merchantProduct(@RequestParam("file") MultipartFile file) {
        var r = cloudinaryService.upload(file, "gig-marketplace/merchant-products");
        return java.util.Map.of("url", r.secureUrl());
    }
    @PostMapping("/service-provider")
    public java.util.Map<String,String> serviceProvider(@RequestParam("file") MultipartFile file) {
        var r = cloudinaryService.upload(file, "gig-marketplace/service-providers");
        return java.util.Map.of("url", r.secureUrl());
    }
    @PostMapping("/service-package")
    public java.util.Map<String,String> servicePackage(@RequestParam("file") MultipartFile file) {
        var r = cloudinaryService.upload(file, "gig-marketplace/service-packages");
        return java.util.Map.of("url", r.secureUrl());
    }
    @PostMapping("/review")
    public java.util.Map<String,String> review(@RequestParam("file") MultipartFile file) {
        var r = cloudinaryService.upload(file, "gig-marketplace/reviews");
        return java.util.Map.of("url", r.secureUrl());
    }
    @PostMapping("/topup")
    public java.util.Map<String,String> topup(@RequestParam("file") MultipartFile file) {
        var r = cloudinaryService.upload(file, "gig-marketplace/topups");
        return java.util.Map.of("url", r.secureUrl());
    }
    @PostMapping("/appeal")
    public java.util.Map<String,String> appeal(@RequestParam("file") MultipartFile file) {
        var r = cloudinaryService.upload(file, "gig-marketplace/appeals");
        return java.util.Map.of("url", r.secureUrl());
    }
    @PostMapping("/rider-document")
    public java.util.Map<String,String> riderDocument(@RequestParam("file") MultipartFile file) {
        var r = cloudinaryService.upload(file, "gig-marketplace/rider-documents");
        return java.util.Map.of("url", r.secureUrl());
    }
    @PostMapping("/order-proof")
    public java.util.Map<String,String> orderProof(@RequestParam("file") MultipartFile file) {
        var r = cloudinaryService.upload(file, "gig-marketplace/order-proofs");
        return java.util.Map.of("url", r.secureUrl());
    }
}
