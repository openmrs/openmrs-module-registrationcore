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

import java.text.Normalizer;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.openmrs.Patient;
import org.openmrs.PersonAddress;
import org.openmrs.PersonName;

/**
 * Database-free per-field scoring rules used to score a candidate patient against the searched-for
 * patient. Birthdates are compared as calendar dates in the server's default time zone. Text is
 * compared after {@link #normalize(String)}.
 */
final class PatientFieldScorer {
	
	static final double NAME_ALL_PARTS_POINTS = 4;
	
	static final double NAME_GIVEN_AND_FAMILY_POINTS = 2;
	
	static final double NAME_ONE_PART_POINTS = 0.5;
	
	static final double GENDER_MATCH_POINTS = 1;
	
	static final double BIRTHDATE_MATCH_POINTS = 10;
	
	/** Birthdates at most this many whole years apart are SIMILAR. */
	static final int BIRTHDATE_SIMILAR_MAX_YEARS = 5;
	
	/** A SIMILAR birthdate gets this many points minus the whole years between the birthdates. */
	static final double BIRTHDATE_SIMILAR_BASE_POINTS = 6;
	
	static final double ADDRESS_FIELD_POINTS = 1;
	
	/** The points for a DIFFERENT gender or birthdate. */
	static final double MISMATCH_PENALTY = -8;
	
	private static final String[] ADDRESS_FIELDS = { "address1", "address2", "cityVillage", "stateProvince", "country",
	        "postalCode" };
	
	/** The OpenMRS gender code for unknown, normalized. It is compared as missing. */
	private static final String UNKNOWN_GENDER = "u";
	
	private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}");
	
	/**
	 * The outcome of scoring one field.
	 */
	static final class Comparison {
		
		private final FieldMatchStatus status;
		
		private final double points;
		
		private final List<String> matchedFields;
		
		/**
		 * @throws IllegalArgumentException if status is null
		 */
		Comparison(FieldMatchStatus status, double points, List<String> matchedFields) {
			if (status == null) {
				throw new IllegalArgumentException("status must not be null");
			}
			this.status = status;
			this.points = points;
			this.matchedFields = Collections.unmodifiableList(new ArrayList<>(matchedFields));
		}
		
		FieldMatchStatus getStatus() {
			return status;
		}
		
		double getPoints() {
			return points;
		}
		
		/**
		 * @return an unmodifiable list; never null
		 */
		List<String> getMatchedFields() {
			return matchedFields;
		}
	}
	
	/**
	 * Compares the searched name with each non-voided name of the candidate and keeps the best. Points:
	 * {@value #NAME_ALL_PARTS_POINTS} when the given, middle and family names are equal,
	 * {@value #NAME_GIVEN_AND_FAMILY_POINTS} when the given and family names are equal,
	 * {@value #NAME_ONE_PART_POINTS} when one part is equal, and 0 otherwise. A blank part is never
	 * equal. The status is MATCH when the given and family names are equal, and SIMILAR otherwise.
	 * <p>
	 * Precondition: the candidate has a name that starts with a typed name part, as the candidates of
	 * {@link ScoringSimilarPatientSearchAlgorithm} do. Thus SIMILAR with 0 points means that the names
	 * start alike but no part is equal. The name is never DIFFERENT.
	 *
	 * @return MISSING when the searched patient has no name or the candidate has only voided names
	 */
	Comparison compareName(Patient searched, Patient candidate) {
		PersonName searchedName = searched.getPersonName();
		if (searchedName == null) {
			return missing();
		}
		Comparison best = null;
		for (PersonName candidateName : candidate.getNames()) {
			if (candidateName.getVoided()) {
				continue;
			}
			Comparison current = compareName(searchedName, candidateName);
			// equal points always have equal status, so the first best name is kept
			if (best == null || current.points > best.points) {
				best = current;
			}
		}
		return best != null ? best : missing();
	}
	
	private Comparison compareName(PersonName searched, PersonName candidate) {
		boolean given = equalValues(searched.getGivenName(), candidate.getGivenName());
		boolean middle = equalValues(searched.getMiddleName(), candidate.getMiddleName());
		boolean family = equalValues(searched.getFamilyName(), candidate.getFamilyName());
		
		List<String> matched = new ArrayList<>();
		if (given) {
			matched.add("names.givenName");
		}
		if (middle) {
			matched.add("names.middleName");
		}
		if (family) {
			matched.add("names.familyName");
		}
		
		double points;
		if (given && middle && family) {
			points = NAME_ALL_PARTS_POINTS;
		} else if (given && family) {
			points = NAME_GIVEN_AND_FAMILY_POINTS;
		} else if (!matched.isEmpty()) {
			points = NAME_ONE_PART_POINTS;
		} else {
			points = 0;
		}
		FieldMatchStatus status = given && family ? FieldMatchStatus.MATCH : FieldMatchStatus.SIMILAR;
		return new Comparison(status, points, matched);
	}
	
	/**
	 * Equal genders are MATCH with {@value #GENDER_MATCH_POINTS} point. Different genders are DIFFERENT
	 * with {@value #MISMATCH_PENALTY} points. A blank gender or the code U (unknown) on either side is
	 * MISSING with 0 points.
	 */
	Comparison compareGender(Patient searched, Patient candidate) {
		String a = normalize(searched.getGender());
		String b = normalize(candidate.getGender());
		if (a == null || b == null || a.equals(UNKNOWN_GENDER) || b.equals(UNKNOWN_GENDER)) {
			return missing();
		}
		if (a.equals(b)) {
			return new Comparison(FieldMatchStatus.MATCH, GENDER_MATCH_POINTS, Collections.singletonList("gender"));
		}
		return new Comparison(FieldMatchStatus.DIFFERENT, MISMATCH_PENALTY, Collections.<String> emptyList());
	}
	
	/**
	 * The same day is MATCH with {@value #BIRTHDATE_MATCH_POINTS} points, unless either birthdate is
	 * estimated. Otherwise birthdates at most {@value #BIRTHDATE_SIMILAR_MAX_YEARS} whole years apart
	 * are SIMILAR with {@value #BIRTHDATE_SIMILAR_BASE_POINTS} points minus the years, and other
	 * birthdates are DIFFERENT with {@value #MISMATCH_PENALTY} points. A missing birthdate on either
	 * side is MISSING with 0 points.
	 */
	Comparison compareBirthdate(Patient searched, Patient candidate) {
		if (searched.getBirthdate() == null || candidate.getBirthdate() == null) {
			return missing();
		}
		LocalDate a = toLocalDate(searched.getBirthdate());
		LocalDate b = toLocalDate(candidate.getBirthdate());
		boolean estimated = Boolean.TRUE.equals(searched.getBirthdateEstimated())
		        || Boolean.TRUE.equals(candidate.getBirthdateEstimated());
		if (a.equals(b) && !estimated) {
			return new Comparison(FieldMatchStatus.MATCH, BIRTHDATE_MATCH_POINTS, Collections.singletonList("birthdate"));
		}
		long years = Math.abs(ChronoUnit.YEARS.between(a, b));
		if (years <= BIRTHDATE_SIMILAR_MAX_YEARS) {
			return new Comparison(FieldMatchStatus.SIMILAR, BIRTHDATE_SIMILAR_BASE_POINTS - years,
			        Collections.singletonList("birthdate"));
		}
		return new Comparison(FieldMatchStatus.DIFFERENT, MISMATCH_PENALTY, Collections.<String> emptyList());
	}
	
	/**
	 * Compares the address fields that the searched patient has (address1, address2, cityVillage,
	 * stateProvince, country and postalCode) with each non-voided address of the candidate, and keeps
	 * the best. Each equal field gives {@value #ADDRESS_FIELD_POINTS} point. The status is MATCH when
	 * all of these fields are equal, SIMILAR when some are equal, DIFFERENT when none are equal and the
	 * candidate has a value in at least one of them, and MISSING otherwise.
	 */
	Comparison compareAddress(Patient searched, Patient candidate) {
		PersonAddress searchedAddress = searched.getPersonAddress();
		if (searchedAddress == null) {
			return missing();
		}
		// typed field -> normalized searched value, in ADDRESS_FIELDS order
		Map<String, String> typed = new LinkedHashMap<>();
		for (String field : ADDRESS_FIELDS) {
			String value = normalize(addressValue(searchedAddress, field));
			if (value != null) {
				typed.put(field, value);
			}
		}
		if (typed.isEmpty()) {
			return missing();
		}
		Comparison best = null;
		for (PersonAddress candidateAddress : candidate.getAddresses()) {
			if (candidateAddress.getVoided()) {
				continue;
			}
			Comparison current = compareAddress(candidateAddress, typed);
			// equal points mean an equal number of equal fields, so two different statuses can only tie
			// at 0 points; then prefer DIFFERENT (a typed field was compared) over MISSING
			if (best == null || current.points > best.points || (current.points == best.points
			        && current.status == FieldMatchStatus.DIFFERENT && best.status == FieldMatchStatus.MISSING)) {
				best = current;
			}
		}
		return best != null ? best : missing();
	}
	
	private Comparison compareAddress(PersonAddress candidate, Map<String, String> typed) {
		int compared = 0;
		List<String> matched = new ArrayList<>();
		for (Map.Entry<String, String> entry : typed.entrySet()) {
			String candidateValue = normalize(addressValue(candidate, entry.getKey()));
			if (candidateValue == null) {
				continue;
			}
			compared++;
			if (candidateValue.equals(entry.getValue())) {
				matched.add("addresses." + entry.getKey());
			}
		}
		FieldMatchStatus status;
		if (matched.size() == typed.size()) {
			status = FieldMatchStatus.MATCH;
		} else if (!matched.isEmpty()) {
			status = FieldMatchStatus.SIMILAR;
		} else if (compared > 0) {
			status = FieldMatchStatus.DIFFERENT;
		} else {
			status = FieldMatchStatus.MISSING;
		}
		return new Comparison(status, matched.size() * ADDRESS_FIELD_POINTS, matched);
	}
	
	private static String addressValue(PersonAddress address, String field) {
		switch (field) {
			case "address1":
				return address.getAddress1();
			case "address2":
				return address.getAddress2();
			case "cityVillage":
				return address.getCityVillage();
			case "stateProvince":
				return address.getStateProvince();
			case "country":
				return address.getCountry();
			case "postalCode":
				return address.getPostalCode();
			default:
				throw new IllegalArgumentException("Unknown address field " + field);
		}
	}
	
	/**
	 * Strips accents, lowercases and trims.
	 *
	 * @return the normalized value, or null if the input is null or blank
	 */
	static String normalize(String s) {
		if (s == null) {
			return null;
		}
		String result = COMBINING_MARKS.matcher(Normalizer.normalize(s, Normalizer.Form.NFD)).replaceAll("")
		        .toLowerCase(Locale.ROOT).trim();
		return result.isEmpty() ? null : result;
	}
	
	private static boolean equalValues(String a, String b) {
		String na = normalize(a);
		return na != null && na.equals(normalize(b));
	}
	
	private static LocalDate toLocalDate(Date date) {
		// copy first: Hibernate can return a java.sql.Date, whose toInstant() throws UnsupportedOperationException
		return new Date(date.getTime()).toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
	}
	
	private static Comparison missing() {
		return new Comparison(FieldMatchStatus.MISSING, 0, Collections.<String> emptyList());
	}
}
