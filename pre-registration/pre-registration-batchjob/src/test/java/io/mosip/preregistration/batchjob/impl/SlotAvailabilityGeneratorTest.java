package io.mosip.preregistration.batchjob.impl;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.test.util.ReflectionTestUtils;

import io.mosip.preregistration.batchjob.code.PreRegBatchContants;
import io.mosip.preregistration.batchjob.entity.AvailibityEntity;
import io.mosip.preregistration.batchjob.helper.CancelAndNotifyHelper;
import io.mosip.preregistration.batchjob.helper.PreRegBatchDBHelper;
import io.mosip.preregistration.batchjob.helper.RestHelper;
import io.mosip.preregistration.batchjob.model.RegistrationCenterDto;
import io.mosip.preregistration.batchjob.repository.utils.BatchJpaRepositoryImpl;
import io.mosip.preregistration.core.code.EventId;
import io.mosip.preregistration.core.common.entity.RegistrationBookingEntity;

/**
 * The lunch entry and a fully booked slot are both stored with zero available kiosks. The job must
 * not treat a fully booked slot as the lunch entry, otherwise it cancels valid bookings and
 * regenerates slots although nothing has changed for the registration center.
 */
@RunWith(JUnit4.class)
public class SlotAvailabilityGeneratorTest {

	@InjectMocks
	private SlotAvailabilityGenerator slotAvailabilityGenerator;

	@Mock
	private RestHelper restHelper;

	@Mock
	private BatchJpaRepositoryImpl batchServiceDAO;

	@Mock
	private PreRegBatchDBHelper batchDBHelper;

	@Mock
	private CancelAndNotifyHelper cancelAndNotifyHelper;

	private static final String CENTER_ID = "10001";

	private static final short KIOSKS = 2;

	private static final int SLOT_MINUTES = 30;

	private static final LocalTime OPEN = LocalTime.of(9, 0);

	private static final LocalTime CLOSE = LocalTime.of(17, 0);

	private static final LocalTime LUNCH_START = LocalTime.of(13, 0);

	private static final LocalTime LUNCH_END = LocalTime.of(14, 0);

	private static final LocalTime FULL_SLOT = LocalTime.of(10, 0);

	private static final LocalTime LATER_SLOT = LocalTime.of(11, 0);

	private RegistrationBookingEntity laterBooking;

	@Before
	public void setUp() {
		MockitoAnnotations.openMocks(this);
		ReflectionTestUtils.setField(slotAvailabilityGenerator, "noOfDaysToSync", 1);
		when(restHelper.getRegistrationHolidayList(anyString(), anyString(), anyInt()))
				.thenReturn(Collections.emptyList());

		laterBooking = booking("33333333333333", LATER_SLOT);
		List<RegistrationBookingEntity> bookings = List.of(booking("11111111111111", FULL_SLOT),
				booking("22222222222222", FULL_SLOT), laterBooking);
		when(batchServiceDAO.findAllPreIds(eq(CENTER_ID), any(LocalDate.class))).thenReturn(bookings);
		when(batchServiceDAO.findAllPreIdsBydateAndBetweenHours(eq(CENTER_ID), any(LocalDate.class),
				any(LocalTime.class), any(LocalTime.class))).thenAnswer(invocation -> {
					LocalTime from = invocation.getArgument(2);
					LocalTime to = invocation.getArgument(3);
					return bookings.stream().filter(booking -> !booking.getSlotFromTime().isBefore(from)
							&& !booking.getSlotFromTime().isAfter(to)).toList();
				});
	}

	private RegistrationBookingEntity booking(String preRegId, LocalTime slotFromTime) {
		RegistrationBookingEntity booking = new RegistrationBookingEntity();
		booking.setPreregistrationId(preRegId);
		booking.setSlotFromTime(slotFromTime);
		return booking;
	}

	private AvailibityEntity slot(LocalTime fromTime, LocalTime toTime, int availableKiosks) {
		AvailibityEntity slot = new AvailibityEntity();
		slot.setRegcntrId(CENTER_ID);
		slot.setFromTime(fromTime);
		slot.setToTime(toTime);
		slot.setAvailableKiosks(availableKiosks);
		return slot;
	}

	private List<AvailibityEntity> slots(LocalTime fromTime, LocalTime toTime) {
		List<AvailibityEntity> slots = new ArrayList<>();
		for (LocalTime time = fromTime; time.isBefore(toTime); time = time.plusMinutes(SLOT_MINUTES)) {
			int availableKiosks = time.equals(FULL_SLOT) ? 0 : KIOSKS;
			slots.add(slot(time, time.plusMinutes(SLOT_MINUTES), availableKiosks));
		}
		return slots;
	}

	private List<AvailibityEntity> slotsWithLunch(LocalTime lunchStart, LocalTime lunchEnd) {
		List<AvailibityEntity> slots = slots(OPEN, lunchStart);
		slots.add(slot(lunchStart, lunchEnd, 0));
		slots.addAll(slots(lunchEnd, CLOSE));
		return slots;
	}

	private void generateSlots(List<AvailibityEntity> existingSlots, LocalTime lunchStart, LocalTime lunchEnd) {
		generateSlots(existingSlots, lunchStart, lunchEnd, CLOSE);
	}

	private void generateSlots(List<AvailibityEntity> existingSlots, LocalTime lunchStart, LocalTime lunchEnd,
			LocalTime centerClose) {
		RegistrationCenterDto center = new RegistrationCenterDto();
		center.setId(CENTER_ID);
		center.setLangCode("eng");
		center.setNumberOfKiosks(KIOSKS);
		center.setPerKioskProcessTime(LocalTime.of(0, SLOT_MINUTES));
		center.setCenterStartTime(OPEN);
		center.setCenterEndTime(centerClose);
		center.setLunchStartTime(lunchStart);
		center.setLunchEndTime(lunchEnd);
		when(restHelper.getRegistrationCenterDetails(any(), any())).thenReturn(List.of(center));
		when(batchServiceDAO.findSlots(any(LocalDate.class), eq(CENTER_ID))).thenReturn(existingSlots);

		slotAvailabilityGenerator.generateRegistrationAvailabilitySlots("partition", List.of("0"));

		verify(restHelper).sendAuditDetails(eq(EventId.PRE_407.toString()), any(), any(), any(), any(), any(), any(),
				any(), any(), any());
	}

	private void verifyNoBookingCancelled() {
		verify(cancelAndNotifyHelper, never()).cancelAndNotifyApplicant(any(), any(), any(), any());
	}

	private void verifySlotsUntouched() {
		verify(batchServiceDAO, never()).deleteSlotsBetweenHours(any(), any(), any(), any());
		verify(batchServiceDAO, never()).deleteSlotForStartTimeEndTime(any(), any(), any(), any());
		verify(batchDBHelper, never()).saveAvailability(any(), any(), any(), any(), any(), any());
	}

	private void verifyLunchSaved(LocalTime lunchStart, LocalTime lunchEnd) {
		verify(batchServiceDAO).deleteSlotsBetweenHours(eq(CENTER_ID), any(LocalDate.class), eq(lunchStart),
				eq(lunchEnd.minusSeconds(1)));
		verify(batchDBHelper).saveAvailability(eq(CENTER_ID), any(), eq(PreRegBatchContants.ZERO_KIOSK),
				any(LocalDate.class), eq(lunchStart), eq(lunchEnd));
	}

	private void verifyFullSlotBookingsCancelled() {
		verify(cancelAndNotifyHelper, times(2)).cancelAndNotifyApplicant(
				argThat(booking -> FULL_SLOT.equals(booking.getSlotFromTime())), any(), any(), any());
		verify(cancelAndNotifyHelper, never()).cancelAndNotifyApplicant(eq(laterBooking), any(), any(), any());
	}

	@Test
	public void should_preserveBookings_when_fullyBookedSlotPrecedesLunch() {
		generateSlots(slotsWithLunch(LUNCH_START, LUNCH_END), LUNCH_START, LUNCH_END);

		verifyNoBookingCancelled();
		verifySlotsUntouched();
	}

	@Test
	public void should_preserveBookings_when_centerHasNoLunch() {
		generateSlots(slots(OPEN, CLOSE), LocalTime.MIDNIGHT, LocalTime.MIDNIGHT);

		verifyNoBookingCancelled();
		verifySlotsUntouched();
	}

	@Test
	public void should_recalculateLunch_when_lunchMoves() {
		LocalTime newLunchStart = LocalTime.of(12, 0);

		generateSlots(slotsWithLunch(LUNCH_START, LUNCH_END), newLunchStart, LUNCH_START);

		verifyNoBookingCancelled();
		verify(batchServiceDAO).deleteSlotForStartTimeEndTime(eq(CENTER_ID), any(LocalDate.class), eq(LUNCH_START),
				eq(LUNCH_END));
		verifyLunchSaved(newLunchStart, LUNCH_START);
	}

	@Test
	public void should_cancelBooking_when_bookingIsInsideMovedLunch() {
		generateSlots(slotsWithLunch(LUNCH_START, LUNCH_END), LATER_SLOT, LocalTime.of(12, 0));

		verify(cancelAndNotifyHelper).cancelAndNotifyApplicant(any(), any(), any(), any());
		verify(cancelAndNotifyHelper).cancelAndNotifyApplicant(eq(laterBooking), any(), any(), any());
	}

	@Test
	public void should_cancelOnlyFullSlotBookings_when_lunchMovesOntoFullyBookedSlot() {
		LocalTime newLunchEnd = FULL_SLOT.plusMinutes(SLOT_MINUTES);

		generateSlots(slotsWithLunch(LUNCH_START, LUNCH_START.plusMinutes(SLOT_MINUTES)), FULL_SLOT, newLunchEnd);

		verifyFullSlotBookingsCancelled();
		verifyLunchSaved(FULL_SLOT, newLunchEnd);
	}

	@Test
	public void should_cancelOnlyFullSlotBookings_when_lunchIsAddedOnFullyBookedSlot() {
		LocalTime lunchEnd = FULL_SLOT.plusMinutes(SLOT_MINUTES);

		generateSlots(slots(OPEN, CLOSE), FULL_SLOT, lunchEnd);

		verifyFullSlotBookingsCancelled();
		verifyLunchSaved(FULL_SLOT, lunchEnd);
	}

	@Test
	public void should_preserveBooking_when_bookingStartsAtLunchEnd() {
		generateSlots(slotsWithLunch(LUNCH_START, LUNCH_END), FULL_SLOT, LATER_SLOT);

		verifyFullSlotBookingsCancelled();
	}

	@Test
	public void should_preserveBookings_when_lunchMovesLaterInTheDay() {
		generateSlots(slotsWithLunch(LocalTime.of(9, 30), FULL_SLOT), LUNCH_START, LUNCH_END);

		verifyNoBookingCancelled();
		verifyLunchSaved(LUNCH_START, LUNCH_END);
	}

	@Test
	public void should_notAddSlotsOutsideCenterHours_when_centerClosesBeforeOldLunch() {
		LocalTime newLunchStart = LocalTime.of(12, 0);

		generateSlots(slotsWithLunch(LUNCH_START, LUNCH_END), newLunchStart, newLunchStart.plusMinutes(SLOT_MINUTES),
				LUNCH_START);

		verify(batchDBHelper, never()).saveAvailability(any(), any(), any(), any(), any(),
				argThat(toTime -> toTime.isAfter(LUNCH_START)));
	}

	@Test
	public void should_cancelBooking_when_bookingStartsSecondsBeforeLunchEnd() {
		generateSlots(slotsWithLunch(LUNCH_START, LUNCH_END), LocalTime.of(10, 30), LATER_SLOT.plusSeconds(30));

		verify(cancelAndNotifyHelper).cancelAndNotifyApplicant(eq(laterBooking), any(), any(), any());
	}
}
