/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.registrationcore.api.search;

import org.junit.Test;
import org.openmrs.Patient;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class PatientAndMatchQualityBestFirstTest {
	
	private PatientAndMatchQuality match(Integer patientId, Double score) {
		Patient patient = new Patient();
		patient.setPatientId(patientId);
		return new PatientAndMatchQuality(patient, score, new ArrayList<>());
	}
	
	private List<PatientAndMatchQuality> sorted(PatientAndMatchQuality... matches) {
		List<PatientAndMatchQuality> list = new ArrayList<>(Arrays.asList(matches));
		Collections.sort(list, PatientAndMatchQuality.BEST_FIRST);
		return list;
	}
	
	@Test
	public void shouldSortInfinityFirst() {
		PatientAndMatchQuality high = match(1, 10.0);
		PatientAndMatchQuality infinite = match(2, Double.POSITIVE_INFINITY);
		
		List<PatientAndMatchQuality> list = sorted(high, infinite);
		
		assertSame(infinite, list.get(0));
		assertSame(high, list.get(1));
	}
	
	@Test
	public void shouldSortNullScoreAfterEveryNonNullScore() {
		PatientAndMatchQuality nullScore = match(1, null);
		PatientAndMatchQuality negativeInfinity = match(2, Double.NEGATIVE_INFINITY);
		PatientAndMatchQuality low = match(3, -5.0);
		
		List<PatientAndMatchQuality> list = sorted(nullScore, negativeInfinity, low);
		
		assertSame(low, list.get(0));
		assertSame(negativeInfinity, list.get(1));
		assertSame(nullScore, list.get(2));
	}
	
	@Test
	public void shouldOrderEqualScoresByPatientIdAscending() {
		PatientAndMatchQuality id5 = match(5, 3.0);
		PatientAndMatchQuality id2 = match(2, 3.0);
		PatientAndMatchQuality id9 = match(9, 3.0);
		
		List<PatientAndMatchQuality> list = sorted(id5, id9, id2);
		
		assertEquals(Arrays.asList(id2, id5, id9), list);
	}
	
	@Test
	public void shouldSortNullPatientIdAfterNonNullIdsForEqualScores() {
		PatientAndMatchQuality noId = match(null, 3.0);
		PatientAndMatchQuality id7 = match(7, 3.0);
		
		List<PatientAndMatchQuality> list = sorted(noId, id7);
		
		assertSame(id7, list.get(0));
		assertSame(noId, list.get(1));
	}
	
	@Test
	public void shouldSortNaNBeforeEveryNumber() {
		PatientAndMatchQuality infinite = match(1, Double.POSITIVE_INFINITY);
		PatientAndMatchQuality nan = match(2, Double.NaN);
		
		List<PatientAndMatchQuality> list = sorted(infinite, nan);
		
		assertSame(nan, list.get(0));
		assertSame(infinite, list.get(1));
	}
	
	@Test(expected = IllegalArgumentException.class)
	public void constructor_shouldRejectNullPatient() {
		new PatientAndMatchQuality(null, 1.0, new ArrayList<>());
	}
}
