package com.restaurantos.service;

import com.restaurantos.dto.reservation.AvailableTableResponse;
import com.restaurantos.dto.reservation.CancelReservationRequest;
import com.restaurantos.dto.reservation.GuestCancelReservationRequest;
import com.restaurantos.dto.reservation.CreateReservationRequest;
import com.restaurantos.dto.reservation.PublicReservationResponse;
import com.restaurantos.dto.reservation.RescheduleReservationRequest;
import com.restaurantos.dto.reservation.DiningZoneResponse;
import com.restaurantos.dto.reservation.ManageTimeSlotResponse;
import com.restaurantos.dto.reservation.ReservationResponse;
import com.restaurantos.dto.reservation.UpdateReservationRequest;
import com.restaurantos.enums.ReservationStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface ReservationService {

    List<DiningZoneResponse> listDiningZones();

    List<AvailableTableResponse> getAvailableTables(Instant reservationTime, Integer guestCount, UUID zoneId);

    ReservationResponse createReservation(CreateReservationRequest request, String idempotencyKey);

    List<ReservationResponse> listReservations(LocalDate date, ReservationStatus status, String search);

    ReservationResponse getReservationById(UUID id);

    ReservationResponse updateReservation(UUID id, UpdateReservationRequest request);

    ReservationResponse checkInReservation(UUID id);

    ReservationResponse cancelReservation(UUID id, CancelReservationRequest request);

    ReservationResponse cancelReservationByCode(GuestCancelReservationRequest request, String idempotencyKey);

    /** Guest looks up their own reservation by booking code + phone (latest state). */
    ReservationResponse lookupReservationByCode(GuestCancelReservationRequest request);

    ReservationResponse markNoShow(UUID id);

    /** Masked reservation view for the holder of the email manage-link token. */
    PublicReservationResponse getReservationByManageToken(String token);

    /** Guest cancels their own reservation through the email manage-link token. */
    PublicReservationResponse cancelReservationByManageToken(String token, CancelReservationRequest request);

    /** Bookable start-time slots for one date, for the email manage-link reschedule page. */
    List<ManageTimeSlotResponse> getManageTimeSlots(String token, LocalDate date);

    /** Guest reschedules their own reservation through the email manage-link token. */
    PublicReservationResponse rescheduleReservationByManageToken(String token, RescheduleReservationRequest request);
}
