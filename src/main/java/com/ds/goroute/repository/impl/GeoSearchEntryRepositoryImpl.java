package com.ds.goroute.repository.impl;

import com.ds.goroute.entity.GeoSearchEntry;
import com.ds.goroute.mapper.GeoMapper;
import com.ds.goroute.repository.GeoSearchEntryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
@RequiredArgsConstructor
public class GeoSearchEntryRepositoryImpl implements GeoSearchEntryRepository {

    private final GeoMapper geoMapper;

    @Override
    public List<GeoSearchEntry> findAll() {
        return geoMapper.findSearchEntries();
    }
}
