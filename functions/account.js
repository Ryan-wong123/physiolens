// Account deletion: what to remove when a user deletes their account.

/** Storage folders that belong to one user. */
function userStoragePrefixes(uid) {
  return [
    // Legacy dance media (R15): deleted by the migration, kept here in case a restore brings it back.
    `danceVideos/${uid}/`,
    `danceThumbnails/${uid}/`,
    `danceTemplates/${uid}/`,
    `groupVideos/${uid}/`,
    `groupThumbnails/${uid}/`,
    `profilePhotos/${uid}/`,
    `exerciseMedia/${uid}/`, // demo videos of exercises they authored
    `verification/${uid}/`, // therapist verification document (normally already purged after the decision)
  ];
}

module.exports = { userStoragePrefixes };
