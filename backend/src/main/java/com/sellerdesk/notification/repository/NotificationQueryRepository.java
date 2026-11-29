package com.sellerdesk.notification.repository;

import com.sellerdesk.common.security.Permission;
import com.sellerdesk.common.security.TenantCriteria;
import com.sellerdesk.notification.model.EmailStatus;
import com.sellerdesk.notification.model.Notification;
import java.util.Collection;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.bson.types.ObjectId;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

/**
 * Lists, counts and read marks. Every query starts with {@code shopId} and is limited to the
 * permissions the user has (index {@code shopId_requiredPermission_createdAt_id}).
 */
@Repository
@RequiredArgsConstructor
public class NotificationQueryRepository {

    private final MongoTemplate mongoTemplate;

    private static Criteria visible(String shopId, Collection<Permission> permissions) {
        return TenantCriteria.of(shopId).and("requiredPermission").in(permissions.stream().map(Enum::name).toList());
    }

    public record ListResult(List<Notification> content, long totalElements) {
    }

    /** Newest first; {@code unreadFor} set → only those that user has not read. */
    public ListResult list(String shopId, Collection<Permission> permissions, String unreadFor, int page, int size) {
        Criteria criteria = visible(shopId, permissions);
        if (unreadFor != null) {
            criteria = criteria.and("readBy").ne(new ObjectId(unreadFor));
        }
        Query query = new Query(criteria);
        long total = mongoTemplate.count(query, Notification.class);
        query.with(Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("_id"))).skip((long) page * size).limit(size);
        return new ListResult(mongoTemplate.find(query, Notification.class), total);
    }

    /** Unread for {@code userId}, counting at most {@code cap} (the badge shows "99+"). */
    public long countUnread(String shopId, Collection<Permission> permissions, String userId, int cap) {
        Query query = new Query(visible(shopId, permissions).and("readBy").ne(new ObjectId(userId))).limit(cap);
        return mongoTemplate.count(query, Notification.class);
    }

    /** @return false if no such notification is visible to the user (unknown, other shop, no permission) */
    public boolean markRead(String shopId, Collection<Permission> permissions, String notificationId, String userId) {
        Query query = new Query(visible(shopId, permissions).and("_id").is(new ObjectId(notificationId)));
        return mongoTemplate.updateFirst(query, new Update().addToSet("readBy", new ObjectId(userId)), Notification.class)
                .getMatchedCount() == 1;
    }

    /** @return how many were unread for the user */
    public long markAllRead(String shopId, Collection<Permission> permissions, String userId) {
        ObjectId user = new ObjectId(userId);
        Query query = new Query(visible(shopId, permissions).and("readBy").ne(user));
        return mongoTemplate.updateMulti(query, new Update().addToSet("readBy", user), Notification.class).getModifiedCount();
    }

    /**
     * Records the email outcome. Called from the mail thread, which has no TenantContext, so the
     * shop is passed in (taken from the notification that was just created).
     */
    public void setEmailStatus(String shopId, Collection<String> notificationIds, EmailStatus status) {
        Query query = new Query(TenantCriteria.of(shopId).and("_id").in(notificationIds.stream().map(ObjectId::new).toList()));
        mongoTemplate.updateMulti(query, new Update().set("email", status), Notification.class);
    }
}
