package com.finance.wealth_service.goal.actions;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.common.Created;
import com.finance.wealth_service.common.RepeatedCreate;
import com.finance.wealth_service.exception.ConflictException;
import com.finance.wealth_service.exception.InvalidRequestException;
import com.finance.wealth_service.exception.NotFoundException;
import com.finance.wealth_service.goal.dto.CreateGoalPhotoRequest;
import com.finance.wealth_service.goal.entity.GoalPhoto;
import com.finance.wealth_service.goal.repository.GoalPhotoRepository;
import com.finance.wealth_service.goal.repository.GoalRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;

@Service
public class CreateGoalPhotoAction {
    private static final int MAX_BYTES = 1_048_576;
    private static final int MAX_PHOTOS = 10;
    private static final byte[] JPEG_START = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};

    private final GoalRepository goals;
    private final GoalPhotoRepository photos;

    public CreateGoalPhotoAction(GoalRepository goals, GoalPhotoRepository photos) {
        this.goals = goals;
        this.photos = photos;
    }

    @Transactional
    public Created<GoalPhoto> execute(AuthenticatedUser user, UUID goalId, CreateGoalPhotoRequest request) {
        goals.findOwnedByForUpdate(goalId, user.subject(), user.issuer())
                .orElseThrow(() -> new NotFoundException("Goal not found"));
        requireSmallJpeg(request.data());
        Optional<GoalPhoto> repeat = RepeatedCreate.of(request.id(),
                () -> photos.findOwnedBy(request.id(), user.subject(), user.issuer()),
                () -> photos.existsById(request.id()),
                stored -> stored.getGoalId().equals(goalId) && Arrays.equals(stored.getData(), request.data()),
                "Photo");
        if (repeat.isPresent()) {
            return Created.repeated(repeat.get());
        }
        if (photos.countByGoalId(goalId) >= MAX_PHOTOS) {
            throw new ConflictException("Goal already has " + MAX_PHOTOS + " photos");
        }
        return Created.made(photos.saveAndFlush(new GoalPhoto(request.id(), goalId, request.data())));
    }

    private static void requireSmallJpeg(byte[] data) {
        if (data.length > MAX_BYTES) {
            throw new InvalidRequestException("Photo is over " + MAX_BYTES + " bytes");
        }
        if (data.length < JPEG_START.length
                || !Arrays.equals(data, 0, JPEG_START.length, JPEG_START, 0, JPEG_START.length)) {
            throw new InvalidRequestException("Photo is not a JPEG");
        }
    }
}
