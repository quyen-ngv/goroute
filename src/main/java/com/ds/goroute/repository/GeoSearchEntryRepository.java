package com.ds.goroute.repository;

import com.ds.goroute.entity.GeoSearchEntry;

import java.util.List;

/** Read-only: every active province and ward as the name search (GeoNameSearch) keeps them. */
public interface GeoSearchEntryRepository {

    List<GeoSearchEntry> findAll();
}
