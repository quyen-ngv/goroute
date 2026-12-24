package com.ds.goroute.mapper;

import com.ds.goroute.entity.GoogleProfileImport;
import com.ds.goroute.entity.GoogleProfileImportItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/** SQL of {@code google_profile_imports} and {@code google_profile_import_items} (V322, epic 09). */
@Mapper
public interface GoogleProfileImportMapper {

    int insert(GoogleProfileImport profileImport);

    /** Status, error, URL and the profile's own facts. */
    int update(GoogleProfileImport profileImport);

    GoogleProfileImport findById(@Param("id") UUID id);

    GoogleProfileImport findByUserId(@Param("userId") UUID userId);

    /** Newest first, with the account and the item counts. */
    List<GoogleProfileImport> findPage(@Param("limit") int limit, @Param("offset") int offset);

    long count();

    int delete(@Param("id") UUID id);

    int deleteItems(@Param("importId") UUID importId);

    /** One review, or fresh photo links for one the import already has and has not used. */
    int insertItem(GoogleProfileImportItem item);

    /** Newest visit first; null filters are not applied. {@code usable} true hides what the rules left out. */
    List<GoogleProfileImportItem> findItems(@Param("importId") UUID importId, @Param("kind") String kind,
                                            @Param("status") String status, @Param("usable") Boolean usable,
                                            @Param("limit") int limit, @Param("offset") int offset);

    long countItems(@Param("importId") UUID importId, @Param("kind") String kind,
                    @Param("status") String status, @Param("usable") Boolean usable);

    /** NEW and FAILED items that can be a check-in at all become QUEUED. */
    int queueItems(@Param("importId") UUID importId, @Param("itemIds") List<UUID> itemIds);

    /** The oldest visit still QUEUED; null when none is left. */
    GoogleProfileImportItem findNextQueued(@Param("importId") UUID importId);

    int finishItem(@Param("id") UUID id, @Param("status") String status, @Param("error") String error,
                   @Param("placeId") UUID placeId, @Param("checkinId") UUID checkinId);

    /** QUEUED back to NEW; {@code importId} null means every import. */
    int unqueue(@Param("importId") UUID importId);

    /** A read cut by a restart never finishes. */
    int failInterruptedReads(@Param("error") String error);
}
