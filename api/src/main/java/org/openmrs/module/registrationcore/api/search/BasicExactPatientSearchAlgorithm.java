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

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Map;

import org.apache.commons.beanutils.PropertyUtils;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.lang.time.DateUtils;
import org.hibernate.Criteria;
import org.hibernate.criterion.Conjunction;
import org.hibernate.criterion.Disjunction;
import org.hibernate.criterion.Order;
import org.hibernate.criterion.Projections;
import org.hibernate.criterion.Restrictions;
import org.openmrs.Patient;
import org.openmrs.PersonName;
import org.openmrs.api.db.hibernate.DbSessionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * Implementation of SimilarPatientSearchAlgorithm that searches for:
 * <ul>
 * <li>Every name must exactly match (on each name component specified on the passed-in
 * patient)</li>
 * <li>Birthdate within 1 year</li>
 * <li>Same gender</li>
 * </ul>
 * You would use this to perform one final check before actually creating a patient, after all data
 * has been filled.
 */
@Service("registrationcore.BasicExactPatientSearchAlgorithm")
public class BasicExactPatientSearchAlgorithm implements SimilarPatientSearchAlgorithm {
	
	@Autowired
	@Qualifier("dbSessionFactory")
	private DbSessionFactory sessionFactory;
	
	@Override
	public List<PatientAndMatchQuality> findSimilarPatients(Patient patient, Map<String, Object> otherDataPoints,
	        Double cutoff, Integer maxResults) {
		Criteria criteria = sessionFactory.getCurrentSession().createCriteria(Patient.class);
		criteria.add(Restrictions.eq("voided", false));
		
		if (patient.getGender() != null) {
			criteria.add(Restrictions.eq("gender", patient.getGender()));
		}
		
		Date birthdateForQuery = null;
		
		// TODO change this to only do a "between" match if patient or match birthdate is estimated, otherwise require an exact birthdate match
		// our query birthdate is the patient birthdate if it known
		if (patient.getBirthdate() != null) {
			birthdateForQuery = patient.getBirthdate();
		}
		// otherwise see if we have an estimated birthdate passed in via "birthdateYears" and "birthdateMonth" parameters (which is what the registration app uses)
		else if (otherDataPoints != null && otherDataPoints.containsKey("birthdateYears")
		        && otherDataPoints.get("birthdateYears") != null) {
			Calendar cal = Calendar.getInstance();
			cal.add(Calendar.YEAR, -(Integer) otherDataPoints.get("birthdateYears"));
			birthdateForQuery = cal.getTime();
		} else if (otherDataPoints != null && otherDataPoints.containsKey("birthdateMonths")
		        && otherDataPoints.get("birthdateMonths") != null) {
			Calendar cal = Calendar.getInstance();
			cal.add(Calendar.MONTH, -(Integer) otherDataPoints.get("birthdateMonths"));
			birthdateForQuery = cal.getTime();
		}
		
		Date fromDate = null;
		Date toDate = null;
		if (birthdateForQuery != null) {
			Calendar cal = Calendar.getInstance();
			cal.setTime(birthdateForQuery);
			cal.add(Calendar.YEAR, -1);
			fromDate = cal.getTime();
			cal.add(Calendar.YEAR, 2);
			toDate = cal.getTime();
			criteria.add(Restrictions.between("birthdate", fromDate, toDate));
		}
		
		if (patient.getNames() != null) {
			addNameCriteria(criteria, patient);
		}
		
		// the name join returns a row per matching name, so select each patient once before limiting
		criteria.setProjection(Projections.distinct(Projections.id()));
		criteria.addOrder(Order.asc("patientId"));
		if (maxResults != null && maxResults > 0) {
			criteria.setMaxResults(maxResults);
		}
		
		boolean estimatedBirthdate = patient.getBirthdate() == null;
		List<PatientAndMatchQuality> matches = new ArrayList<PatientAndMatchQuality>();
		for (Integer patientId : ((List<Integer>) criteria.list())) {
			Patient matchingPatient = (Patient) sessionFactory.getCurrentSession().get(Patient.class, patientId);
			List<FieldMatchResult> fieldResults = getFieldResults(patient, matchingPatient, birthdateForQuery,
			    estimatedBirthdate, fromDate, toDate);
			matches.add(new PatientAndMatchQuality(matchingPatient, cutoff, getMatchedFields(fieldResults), fieldResults));
		}
		return matches;
	}
	
	/**
	 * Compares the match with the searched patient for each field the search used. The exact search
	 * doesn't score fields, so each result's score is 0.
	 * <ul>
	 * <li>name: MATCH if every name part searched on is stored on one of the match's names and equal,
	 * ignoring case, or SIMILAR if some of them are stored as nothing, which the search also
	 * accepts</li>
	 * <li>gender: MATCH, as the search requires the same gender</li>
	 * <li>birthdate: MATCH if neither birthdate is estimated and they're on the same day, otherwise
	 * SIMILAR, as the search accepts a birthdate within a year either way</li>
	 * </ul>
	 *
	 * @param birthdate the birthdate searched on, or null if the search had no birthdate or age
	 * @param estimatedBirthdate whether the birthdate was worked out from an estimated age
	 * @param fromDate the earliest birthdate the search accepts, or null if birthdate is null
	 * @param toDate the latest birthdate the search accepts, or null if birthdate is null
	 */
	List<FieldMatchResult> getFieldResults(Patient patient, Patient match, Date birthdate, boolean estimatedBirthdate,
	        Date fromDate, Date toDate) {
		List<FieldMatchResult> fieldResults = new ArrayList<FieldMatchResult>();
		
		FieldMatchStatus nameStatus = null;
		for (PersonName patientName : patient.getNames()) {
			nameStatus = FieldComparisons.closer(nameStatus, compareName(patientName, match));
		}
		if (nameStatus != null) {
			fieldResults.add(new FieldMatchResult(FieldMatchResult.NAME, nameStatus, 0));
		}
		
		if (!StringUtils.isBlank(patient.getGender())) {
			fieldResults.add(new FieldMatchResult(FieldMatchResult.GENDER,
			        FieldComparisons.compareGender(patient.getGender(), match.getGender()), 0));
		}
		
		if (birthdate != null) {
			FieldMatchStatus birthdateStatus;
			if (match.getBirthdate() == null) {
				birthdateStatus = FieldMatchStatus.MISSING;
			} else if (!estimatedBirthdate && !Boolean.TRUE.equals(match.getBirthdateEstimated())
			        && DateUtils.isSameDay(birthdate, match.getBirthdate())) {
				birthdateStatus = FieldMatchStatus.MATCH;
			} else if (!match.getBirthdate().before(fromDate) && !match.getBirthdate().after(toDate)) {
				birthdateStatus = FieldMatchStatus.SIMILAR;
			} else {
				birthdateStatus = FieldMatchStatus.DIFFERENT;
			}
			fieldResults.add(new FieldMatchResult(FieldMatchResult.BIRTHDATE, birthdateStatus, 0));
		}
		return fieldResults;
	}
	
	/**
	 * @return the fields that matched or were similar, named the way this search has always named them
	 */
	private static List<String> getMatchedFields(List<FieldMatchResult> fieldResults) {
		List<String> matchedFields = new ArrayList<String>();
		for (FieldMatchResult result : fieldResults) {
			if (result.getStatus() == FieldMatchStatus.MATCH || result.getStatus() == FieldMatchStatus.SIMILAR) {
				matchedFields.add(FieldMatchResult.NAME.equals(result.getField()) ? "personName" : result.getField());
			}
		}
		return matchedFields;
	}
	
	/**
	 * @return the closest status over the match's names, comparing every name part this search uses,
	 *         MISSING if it has none of the parts searched on, or null if the searched name is blank
	 */
	private FieldMatchStatus compareName(PersonName patientName, Patient match) {
		String[] searched = nameParts(patientName);
		if (FieldComparisons.allBlank(searched)) {
			return null;
		}
		FieldMatchStatus status = FieldMatchStatus.MISSING;
		for (PersonName matchName : match.getNames()) {
			if (!matchName.getVoided()) {
				status = FieldComparisons.closer(status,
				    FieldComparisons.compareParts(searched, nameParts(matchName), new boolean[searched.length]));
			}
		}
		return status;
	}
	
	private String[] nameParts(PersonName name) {
		String[] parts = new String[nameFields.length];
		for (int i = 0; i < nameFields.length; i++) {
			try {
				parts[i] = (String) PropertyUtils.getProperty(name, nameFields[i]);
			}
			catch (Exception e) {
				throw new IllegalStateException("Couldn't get name field " + nameFields[i]);
			}
		}
		return parts;
	}
	
	private String[] nameFields = new String[] { "prefix", "givenName", "middleName", "familyNamePrefix", "familyName",
	        "familyName2", "familyNameSuffix", "degree" };
	
	private void addNameCriteria(Criteria criteria, Patient patient) {
		criteria.createAlias("names", "names");
		for (PersonName name : patient.getNames()) {
			criteria.add(Restrictions.eq("names.voided", false));
			
			Conjunction and = Restrictions.conjunction();
			for (String nameField : nameFields) {
				try {
					String value = (String) PropertyUtils.getProperty(name, nameField);
					// if this name component is defined on the patient we are creating
					if (StringUtils.isNotEmpty(value)) {
						// then it must either match exactly, or be null, on an existing patient, to return a match
						Disjunction or = Restrictions.disjunction();
						or.add(Restrictions.isNull("names." + nameField));
						or.add(Restrictions.eq("names." + nameField, value));
						and.add(or);
					}
				}
				catch (Exception e) {
					throw new IllegalStateException("Couldn't get name field " + nameField);
				}
			}
			criteria.add(and);
		}
	}
	
}
